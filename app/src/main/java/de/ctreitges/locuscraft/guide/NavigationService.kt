package de.ctreitges.locuscraft.guide

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.diagnostics.CrashLog
import de.ctreitges.locuscraft.navigation.Announcement
import de.ctreitges.locuscraft.navigation.GuidanceSession
import de.ctreitges.locuscraft.navigation.GuidanceTarget
import de.ctreitges.locuscraft.navigation.NavFix
import de.ctreitges.locuscraft.navigation.RerouteFailure
import de.ctreitges.locuscraft.navigation.RerouteRequest
import de.ctreitges.locuscraft.routing.BRouterEngine
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.routing.files.RoutingFiles
import de.ctreitges.locuscraft.settings.SettingsStore
import de.ctreitges.locuscraft.ui.brokenRouteNotes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Navigation und „Track folgen“ als Vordergrunddienst vom Typ „location“: läuft mit Bildschirm aus und im Hintergrund
 * weiter, parallel zur Aufzeichnung (eigener Dienst, eigene Benachrichtigung — der Aufzeichnungsdienst richtet sich
 * nach der Datenbank und endet ohne aktive Aufzeichnung). Je Fix: [GuidanceSession] → Ansagen ([Speaker]), Anzeige
 * ([NavigationHub]), Benachrichtigung; nach „Route verlassen“ rechnet er offline mit BRouter neu (Dauer im Log).
 */
// Context7: Android „Foreground service types“ (location, startForeground mit Typ aus der sichtbaren App) wie
// RecordingService; LocationManager.requestLocationUpdates(GPS_PROVIDER, …).
class NavigationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notifications: NavigationNotification
    private lateinit var speaker: Speaker
    private var session: GuidanceSession? = null
    /** Eine Engine, eine Berechnung zur Zeit ([engineLock]): sonst löscht ein abgebrochener Lauf den Griff des neuen. */
    @Volatile
    private var engine: BRouterEngine? = null
    private val engineLock = Mutex()
    private var rerouteJob: Job? = null
    private var finishJob: Job? = null
    private var watchJob: Job? = null
    private var rerouteStartedAt = 0L
    private var listening = false
    private var inForeground = false
    private var lastFixAt = 0L
    private var startedAt = 0L
    private var noGps = false
    private var voice = VoiceStatus.STARTING
    private var lastNotice: Pair<String, String>? = null
    private var finishing = false

    private val listener = LocationListener { location: Location -> onFix(location) }

    override fun onCreate() {
        super.onCreate()
        CrashLog(this).install()
        notifications = NavigationNotification(this)
        speaker = Speaker(this) { status ->
            scope.launch {
                voice = status
                publish()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start()
            else -> stopNavigation() // ACTION_STOP, oder Neustart ohne Intent: die Navigation lebt nur im Prozess
        }
        return START_NOT_STICKY
    }

    private fun start() {
        val target = NavigationHub.pending
        NavigationHub.pending = null
        if (target == null) {
            // Zweiter Start ohne neues Ziel (Doppeltippen): laufende Führung behalten (Review PR #23). Ohne Führung
            // erst in den Vordergrund (Pflicht nach startForegroundService), dann beenden.
            if (session == null) {
                enterForeground()
                stopNavigation()
            }
            return
        }
        if (!enterForeground()) {
            stopNavigation()
            return
        }
        cancelReroute()
        finishJob?.cancel() // Ende-Zeitgeber der vorigen, schon erreichten Führung gilt nicht für die neue
        finishJob = null
        finishing = false
        session = GuidanceSession(target)
        startedAt = SystemClock.elapsedRealtime()
        lastFixAt = 0L
        noGps = false
        lastNotice = null
        Log.i(TAG, "Start ${if (target is GuidanceTarget.FollowTrack) "Track" else "Route"}")
        startListening()
        publish()
        watchGps()
    }

    private fun enterForeground(): Boolean {
        if (inForeground) return true
        return try {
            ServiceCompat.startForeground(
                this,
                NavigationNotification.ID,
                notifications.build(getString(R.string.nav_title), getString(R.string.nav_waiting_gps)),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
            inForeground = true
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "Vordergrunddienst nicht erlaubt", e)
            false
        } catch (e: IllegalStateException) { // ForegroundServiceStartNotAllowedException
            Log.w(TAG, "Vordergrunddienst nicht erlaubt", e)
            false
        }
    }

    /**
     * Ansagen und Warnton nur bei eingeschalteter Sprachausgabe (Einstellung, bei jeder Ansage frisch gelesen — ein
     * Umschalten wirkt sofort); sonst bleibt die Navigation still und schreibt nur ins Log („Stumm …“).
     */
    private fun announce(announcements: List<Announcement>, beep: Boolean = false) {
        if (!SettingsStore.load(this).voice) {
            announcements.forEach { Log.i(TAG, "Stumm (Sprachausgabe aus) ${it.kind}: ${it.text}") }
            return
        }
        if (beep) speaker.beep()
        speaker.say(announcements)
    }

    private fun onFix(location: Location) {
        val current = session ?: return
        if (current.view.finished) return
        lastFixAt = SystemClock.elapsedRealtime()
        noGps = false
        val fix = NavFix(location.latitude, location.longitude, if (location.hasAccuracy()) location.accuracy.toDouble() else null)
        val step = current.update(fix)
        announce(step.announcements, beep = NavFormat.needsBeep(current.view, step.announcements))
        if (step.cancelReroute) {
            Log.i(TAG, "Neuberechnung verworfen (zurück auf der Route)")
            cancelReroute()
        }
        step.reroute?.let(::reroute)
        publish()
        if (current.view.finished) finishLater()
    }

    /** Offline neu rechnen; das Ergebnis gilt nur, wenn die Sitzung noch darauf wartet ([RerouteRequest.id]). */
    private fun reroute(request: RerouteRequest) {
        cancelReroute()
        rerouteStartedAt = SystemClock.elapsedRealtime()
        rerouteJob = scope.launch {
            val result = engineLock.withLock {
                withContext(Dispatchers.Default) {
                    try {
                        val e = engine ?: RoutingFiles.engine(this@NavigationService).also { engine = it }
                        val attempt = brokenRouteNotes(this@NavigationService).attempt(TileName.tilesNear(request.waypoints))
                        attempt.finished(e.route(request.waypoints, request.profile)) { !isActive }
                    } catch (e: Exception) { // Profile nicht kopierbar o. Ä.: wie „kein Weg“
                        RouteResult.Failed(e.message ?: e.toString())
                    }
                }
            }
            val ms = SystemClock.elapsedRealtime() - rerouteStartedAt
            val current = session ?: return@launch
            when (result) {
                is RouteResult.Success -> {
                    val used = current.rerouted(request.id, result.route)
                    Log.i(TAG, "Neuberechnung $ms ms: ${result.route.lengthM} m, ${request.waypoints.size} Wegpunkte, übernommen=$used")
                }
                RouteResult.Cancelled -> Log.i(TAG, "Neuberechnung abgebrochen nach $ms ms")
                is RouteResult.MissingTiles, is RouteResult.BrokenTiles -> {
                    Log.i(TAG, "Neuberechnung $ms ms: keine Routing-Daten ($result)")
                    announce(current.rerouteFailed(request.id, RerouteFailure.NO_DATA))
                }
                else -> {
                    Log.i(TAG, "Neuberechnung $ms ms: kein Weg ($result)")
                    announce(current.rerouteFailed(request.id, RerouteFailure.NO_ROUTE))
                }
            }
            publish()
        }
    }

    private fun cancelReroute() {
        rerouteJob?.cancel()
        rerouteJob = null
        engine?.cancel()
    }

    /** „Kein GPS“, wenn seit [NO_GPS_AFTER_MS] kein Fix kam; die Führung läuft weiter, sobald wieder Fixes kommen. */
    private fun watchGps() {
        watchJob?.cancel()
        watchJob = scope.launch {
            while (session != null && !finishing) {
                delay(GPS_CHECK_MS)
                val since = if (lastFixAt == 0L) startedAt else lastFixAt
                val lost = SystemClock.elapsedRealtime() - since > NO_GPS_AFTER_MS
                if (lost != noGps) {
                    noGps = lost
                    Log.i(TAG, if (lost) "Kein GPS" else "GPS wieder da")
                    publish()
                }
            }
        }
    }

    private fun publish() {
        val view = session?.view ?: return
        val state = NavState(view, noGps, voice)
        NavigationHub.publish(state)
        val notice = noticeOf(state)
        if (notice != lastNotice && inForeground) {
            lastNotice = notice
            notifications.update(notifications.build(notice.first, notice.second, warning = view.off || noGps))
        }
    }

    private fun noticeOf(state: NavState): Pair<String, String> {
        val view = state.view
        val title = if (view.isTrack) getString(R.string.nav_track_title, view.title.orEmpty()) else getString(R.string.nav_title)
        val rest = getString(R.string.nav_remaining, NavFormat.remaining(view.remainingM, view.remainingS))
        val text = when {
            view.finished -> getString(if (view.isTrack) R.string.nav_track_end else R.string.nav_arrived)
            state.noGps -> getString(R.string.nav_no_gps)
            view.waitingForFix -> getString(R.string.nav_waiting_gps)
            view.rerouting -> getString(R.string.nav_rerouting)
            view.off -> getString(if (view.isTrack) R.string.nav_track_left else R.string.nav_off_route, NavFormat.turnDistance(view.offsetM))
            view.nextTurn != null -> "${view.nextTurn.label} · ${NavFormat.turnDistance(view.nextTurn.distanceM)} · $rest"
            else -> rest
        }
        return title to text
    }

    /** Ziel erreicht: die letzte Ansage noch aussprechen lassen, dann GPS aus und Dienst beenden; die Anzeige bleibt. */
    private fun finishLater() {
        if (finishing) return
        finishing = true
        finishJob = scope.launch {
            delay(FINISH_DELAY_MS)
            stopListening()
            leaveForeground()
            stopSelf()
        }
    }

    private fun stopNavigation() {
        cancelReroute()
        finishJob?.cancel()
        watchJob?.cancel()
        session = null
        NavigationHub.publish(null)
        stopListening()
        leaveForeground()
        stopSelf()
    }

    private fun leaveForeground() {
        if (!inForeground) return
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        inForeground = false
    }

    @SuppressLint("MissingPermission") // Ohne Erlaubnis startet der Dienst gar nicht erst (enterForeground).
    private fun startListening() {
        if (listening) return
        try {
            getSystemService(LocationManager::class.java)
                .requestLocationUpdates(LocationManager.GPS_PROVIDER, UPDATE_INTERVAL_MS, 0f, listener, Looper.getMainLooper())
            listening = true
        } catch (e: RuntimeException) { // SecurityException (Erlaubnis entzogen), IllegalArgumentException (kein GPS)
            Log.e(TAG, "Standort nicht verfügbar", e)
            noGps = true
        }
    }

    private fun stopListening() {
        if (!listening) return
        getSystemService(LocationManager::class.java).removeUpdates(listener)
        listening = false
    }

    override fun onDestroy() {
        stopListening()
        cancelReroute()
        speaker.shutdown()
        scope.cancel()
        // Beendet ohne „Ziel erreicht“ (z. B. vom System): keine stehengebliebene Anzeige.
        if (session?.view?.finished != true) NavigationHub.publish(null)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LcNav"
        private const val UPDATE_INTERVAL_MS = 1_000L
        private const val GPS_CHECK_MS = 2_000L
        private const val NO_GPS_AFTER_MS = 15_000L
        private const val FINISH_DELAY_MS = 10_000L
        const val ACTION_START = "de.ctreitges.locuscraft.navigation.START"
        const val ACTION_STOP = "de.ctreitges.locuscraft.navigation.STOP"

        /** Aus der sichtbaren App: [target] ablegen und den Dienst (neu) starten; eine laufende Navigation wird ersetzt. */
        fun start(context: Context, target: GuidanceTarget) {
            NavigationHub.pending = target
            ContextCompat.startForegroundService(context, Intent(context, NavigationService::class.java).setAction(ACTION_START))
        }

        fun stop(context: Context) {
            NavigationHub.publish(null)
            context.startService(Intent(context, NavigationService::class.java).setAction(ACTION_STOP))
        }
    }
}

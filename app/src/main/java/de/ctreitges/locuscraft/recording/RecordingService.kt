package de.ctreitges.locuscraft.recording

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.altitude.AltitudeConverter
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.diagnostics.CrashLog
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Track-Aufzeichnung als Vordergrunddienst vom Typ „location“ (F16–F20).
 * - Jeder Punkt, den der Profil-Filter durchlässt, wird sofort in Room geschrieben.
 * - Der Zustand (aufzeichnend/pausiert/beendet, Bewegungszeit) steht in der Datenbank, nicht nur im Speicher.
 * - START_STICKY: endet der Prozess, startet Android den Dienst neu (Intent = null) und er setzt aus der DB fort.
 *   Verweigert Android das, steht die Aufzeichnung als „unterbrochen“ in der DB und läuft beim Öffnen weiter.
 * - Fehler (Speicher, GPS, Befehl nicht gespeichert) sammelt [health]; Karte und Benachrichtigung zeigen dasselbe
 *   ([RecordingHub]). Die Regeln stehen in [RecordingRules], hier nur die Anbindung an Android.
 * Befehle und Schreibvorgänge laufen nacheinander unter [lock], damit Pause/Stopp nie zwischen zwei Punkte fällt.
 */
// Context7: Android „Foreground service types“ (location: FOREGROUND_SERVICE_LOCATION, Laufzeit-Erlaubnis
// FINE/COARSE, Start nur aus dem Vordergrund — „while-in-use“) und ServiceCompat.startForeground mit Typ.
class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lock = Mutex()
    private val locations = Channel<Location>(Channel.UNLIMITED)
    private val altitudes = AltitudeConverter()
    private val dao by lazy { AppDatabase.get(this).trackDao() }
    private val marks by lazy { AliveMarkFile.of(this) }
    private lateinit var notifications: RecordingNotification
    private var recorder: RecorderState? = null
    private var listening = false
    private var inForeground = false
    private var current: TrackEntity? = null
    private var pausedShown = false
    private var health = RecordingHealth()
    private var gap: RecordingGap? = null
    private var storageCheckedAt = 0L
    private var markedAt: Long? = null
    private var pulse: Job? = null

    // Context7: Android LocationListener — onProviderDisabled kommt auch sofort nach der Anmeldung, wenn der
    // Anbieter aus ist; nach dem Einschalten liefert dieselbe Anmeldung wieder Positionen.
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            locations.trySend(location)
        }

        override fun onProviderEnabled(provider: String) = providerChanged()

        override fun onProviderDisabled(provider: String) = providerChanged()
    }

    override fun onCreate() {
        super.onCreate()
        CrashLog(this).install()
        notifications = RecordingNotification(this)
        // Meereshöhe außerhalb des Haupt-Threads ergänzen (beim ersten Mal lädt Android das Geoid-Modell), dann der
        // Reihe nach schreiben — ein Punkt nach dem anderen, Reihenfolge bleibt.
        scope.launch {
            for (location in locations) {
                withContext(Dispatchers.IO) {
                    GpsSample.addSeaLevel(location) { altitudes.addMslAltitudeToLocation(this@RecordingService, it) }
                }
                lock.withLock { write(GpsSample.of(location)) }
                markAlive()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_RESTORE
        if (!enterForeground()) {
            // Neustart aus dem Hintergrund verweigert (Standort nur „bei Nutzung der App“). Damit die Zwangspause weder
            // als Bewegungszeit zählt noch als gerade Linie in die Strecke eingeht: in der DB pausieren, dann Hinweis.
            scope.launch {
                lock.withLock { applyWithoutForeground(action) }
                stopSelf() // Meldung bleibt in RecordingHub stehen
            }
            return START_NOT_STICKY
        }
        val profile = intent?.getStringExtra(EXTRA_PROFILE)?.let { RecordingProfile.valueOf(it) } ?: RecordingProfile.WALK
        scope.launch { lock.withLock { handleSafely(action, profile) } }
        return START_STICKY
    }

    private fun enterForeground(): Boolean {
        if (inForeground) return true
        return try {
            ServiceCompat.startForeground(
                this,
                RecordingNotification.ID,
                notifications.starting(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
            inForeground = true
            notifications.clearInterrupted()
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
     * Regel: [RecordingRules.withoutForeground]; eine Zwangspause meldet die laute Benachrichtigung. Scheitert auch das
     * Schreiben, meldet sie die Unterbrechung trotzdem: In der DB steht dann noch RECORDING, beim Öffnen geht es weiter.
     */
    private suspend fun applyWithoutForeground(action: String) {
        val mark = marks.read()
        try {
            val updated = dao.applyWithoutForeground(action, System.currentTimeMillis(), mark)
            when {
                updated == null -> if (action == ACTION_START) RecordingHub.publish(RecordingStatus(RecordingProblem.PERMISSION_MISSING))
                RecordingRules.interruptedSince(updated) != null -> notifications.showInterrupted()
                updated.state == TrackState.STOPPED -> notifications.clearInterrupted()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Unterbrechung nicht gespeichert", e)
            val problem = if (action == ACTION_START) RecordingProblem.START_FAILED else RecordingProblem.STANDS
            RecordingHub.publish(RecordingStatus(problem, mark = mark))
            notifications.showInterrupted()
        }
    }

    private fun preciseAllowed() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private suspend fun handleSafely(action: String, profile: RecordingProfile) {
        // Mit nur ungefährem Standort darf der Dienst zwar in den Vordergrund, bekäme aber keine brauchbaren Punkte.
        if (!preciseAllowed()) {
            applyWithoutForeground(action)
            close()
            return
        }
        try {
            handle(action, profile)
            if (health.command != null) {
                health = health.copy(command = null)
                refresh()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // Datenbank: Speicher voll o. Ä. Der Stand in der DB gilt weiter, nichts geht verloren.
            Log.e(TAG, "Befehl nicht ausgeführt: $action", e)
            commandFailed(action)
        }
    }

    /** Läuft die Aufzeichnung oder steht sie in Pause, bleibt es dabei, mit Hinweis; sonst endet der Dienst mit Meldung. */
    private suspend fun commandFailed(action: String) {
        if (recorder != null || pausedShown) {
            health = health.copy(command = RecordingProblem.COMMAND_FAILED)
            refresh()
            return
        }
        // Es zeichnet niemand auf: nur das melden, nichts anderes davor.
        val problem = if (action == ACTION_START) RecordingProblem.START_FAILED else RecordingProblem.STANDS
        RecordingHub.publish(RecordingStatus(problem, gap, marks.read()))
        if (action != ACTION_START) notifications.showInterrupted()
        close()
    }

    private suspend fun handle(action: String, profile: RecordingProfile) {
        val now = System.currentTimeMillis()
        val active = dao.activeTrack()
        when (action) {
            ACTION_START -> if (active == null) {
                val track = RecordingRules.start(now, profile, defaultName(now))
                begin(track.copy(id = dao.insertTrack(track)))
            } else {
                restore(active)
            }
            // Pause/Weiter schreiben den neuen Zustand und richten den Dienst danach nur nach der DB aus: doppeltes
            // Tippen oder ein veralteter Knopf in der Benachrichtigung ändern so nichts.
            ACTION_PAUSE -> if (active != null) {
                val paused = end(action, active, now)
                if (paused != active) dao.updateTrack(paused)
                restore(paused)
            }
            ACTION_RESUME -> if (active != null && RecordingRules.interruptedSince(active) != null) {
                restore(active)
            } else if (active != null) {
                val resumed = RecordingRules.resume(active, now)
                if (resumed != active) dao.updateTrack(resumed)
                restore(resumed)
            }
            ACTION_STOP -> {
                if (active != null) dao.updateTrack(end(action, active, now))
                finish()
            }
            else -> restore(active)
        }
    }

    private suspend fun end(action: String, active: TrackEntity, now: Long): TrackEntity =
        RecordingRules.end(action, active, recordingHere = recorder?.trackId == active.id, dao.lastPoint(active.id)?.timeMillis, now, marks.read())

    /**
     * Nach Neustart oder erneutem Öffnen der App: dort weitermachen, wo die Datenbank steht. Zeichnet dieser Dienst
     * nicht gerade selbst auf, war die Aufzeichnung unterbrochen ([RecordingRules.reopen]).
     */
    private suspend fun restore(stored: TrackEntity?) {
        val active = if (stored == null || recorder?.trackId == stored.id) stored else reopen(stored)
        when (RecordingRules.restartAction(active)) {
            RestartAction.RESUME_RECORDING -> if (recorder?.trackId != active!!.id || !listening) begin(active)
            RestartAction.SHOW_PAUSED -> showPaused()
            RestartAction.STOP_SERVICE -> finish()
        }
    }

    private suspend fun reopen(stored: TrackEntity): TrackEntity {
        val reopened = RecordingRules.reopen(stored, dao.lastPoint(stored.id)?.timeMillis, System.currentTimeMillis(), marks.read())
        if (reopened.track != stored) dao.updateTrack(reopened.track)
        reopened.gap?.let { gap = it }
        return reopened.track
    }

    /** Abschnitt und Filterbezug kommen aus der DB ([RecordingRules.restore]), nicht aus dem Speicher. */
    private suspend fun begin(track: TrackEntity) {
        recorder = RecordingRules.restore(track, dao.lastPoint(track.id))
        current = track
        pausedShown = false
        RecordingHub.serviceActive = true
        health = RecordingHealth(storageLow = storageLow())
        startListening()
        refresh()
        // Ohne Empfang (Hütte) kommen keine Positionen, dann gibt dieser Takt den Merker. delay weckt das Handy nicht.
        pulse?.cancel()
        pulse = scope.launch {
            while (current != null) {
                markAlive()
                delay(ALIVE_STEP_MS)
            }
        }
    }

    /** Merkt sich höchstens alle [ALIVE_STEP_MS], dass dieser Dienst gerade aufzeichnet ([AliveMark]). */
    private suspend fun markAlive() {
        val track = current ?: return
        val resumedAt = track.resumedAtMillis ?: return
        val now = SystemClock.elapsedRealtime()
        if (markedAt?.let { now - it < ALIVE_STEP_MS } == true) return
        markedAt = now
        marks.write(AliveMark(track.id, resumedAt, System.currentTimeMillis()))
    }

    /** Stand an Karte ([RecordingHub]) und Benachrichtigung geben. */
    private fun refresh() {
        val problem = health.problem
        RecordingHub.publish(RecordingStatus(problem, gap))
        val track = current
        val now = System.currentTimeMillis()
        when {
            track != null && problem != null -> notifications.update(notifications.problem(RecordingTexts.problem(problem)))
            track != null -> notifications.update(notifications.recording(RecordingRules.activeMillis(track, now), now))
            pausedShown -> notifications.update(notifications.paused(problem?.let(RecordingTexts::problem)))
        }
    }

    private fun showPaused() {
        recorder = null
        current = null
        stopListening()
        pausedShown = true
        RecordingHub.serviceActive = true
        health = RecordingHealth()
        gap = null
        refresh()
    }

    private fun freeBytes(): Long = filesDir.usableSpace

    private fun storageLow(): Boolean {
        storageCheckedAt = SystemClock.elapsedRealtime()
        return freeBytes() < RecordingRules.LOW_STORAGE_BYTES
    }

    private fun providerChanged() {
        if (!listening) return
        updateProviderHealth()
        refresh()
    }

    private fun updateProviderHealth() {
        val manager = getSystemService(LocationManager::class.java)
        val on = manager.isLocationEnabled
        health = health.copy(locationOff = !on, noGps = on && !manager.isProviderEnabled(LocationManager.GPS_PROVIDER))
    }

    private suspend fun write(sample: Sample) {
        val state = recorder ?: return
        if (!PointFilter.accept(state.last, sample, state.profile)) return
        try {
            dao.insertPoint(RecordingRules.point(state, sample))
            recorder = state.copy(last = sample)
            // Auf einer langen Tour kann der Platz erst unterwegs knapp werden.
            val checkStorage = SystemClock.elapsedRealtime() - storageCheckedAt >= STORAGE_CHECK_MS
            val updated = health.copy(write = null, storageLow = if (checkStorage) storageLow() else health.storageLow)
            if (updated != health) {
                health = updated
                refresh()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Speicher voll o. Ä.: Aufzeichnung läuft weiter, Hinweis auf Karte und Benachrichtigung; nächster Punkt versucht es erneut.
            Log.e(TAG, "Punkt nicht gespeichert", e)
            val problem = RecordingRules.writeProblem(e, freeBytes())
            if (health.write != problem) {
                health = health.copy(write = problem)
                refresh()
            }
        }
    }

    @SuppressLint("MissingPermission") // Ohne genaue Erlaubnis kommt der Dienst nicht bis hier (handleSafely).
    private fun startListening() {
        if (listening) {
            updateProviderHealth()
            return
        }
        try {
            getSystemService(LocationManager::class.java)
                .requestLocationUpdates(LocationManager.GPS_PROVIDER, UPDATE_INTERVAL_MS, 0f, listener, Looper.getMainLooper())
            listening = true
            updateProviderHealth()
        } catch (e: RuntimeException) { // SecurityException (Erlaubnis entzogen), IllegalArgumentException (kein GPS)
            Log.e(TAG, "Standort nicht verfügbar", e)
            health = health.copy(noGps = true)
        }
    }

    private fun stopListening() {
        if (!listening) return
        getSystemService(LocationManager::class.java).removeUpdates(listener)
        listening = false
    }

    /** Aufzeichnung zu Ende: keine Meldung bleibt stehen. */
    private fun finish() {
        RecordingHub.clear()
        close()
    }

    /** Dienst beenden; was [RecordingHub] meldet, bleibt stehen (gescheiterter Start, fehlende Erlaubnis). */
    private fun close() {
        RecordingHub.serviceActive = false
        recorder = null
        current = null
        pausedShown = false
        health = RecordingHealth()
        gap = null
        stopListening()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        inForeground = false
        stopSelf()
    }

    private fun defaultName(nowMillis: Long): String = getString(
        R.string.recording_default_name,
        LiveFormat.dateTime(nowMillis), // immer 24 h (N3), nicht nach Geräte-Locale
    )

    override fun onDestroy() {
        RecordingHub.serviceActive = false
        stopListening()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RecordingService"
        private const val UPDATE_INTERVAL_MS = 1_000L
        private const val STORAGE_CHECK_MS = 60_000L
        private const val ALIVE_STEP_MS = 30_000L
        const val ACTION_START = "de.ctreitges.locuscraft.recording.START"
        const val ACTION_PAUSE = "de.ctreitges.locuscraft.recording.PAUSE"
        const val ACTION_RESUME = "de.ctreitges.locuscraft.recording.RESUME"
        const val ACTION_STOP = "de.ctreitges.locuscraft.recording.STOP"
        const val ACTION_RESTORE = "de.ctreitges.locuscraft.recording.RESTORE"
        private const val EXTRA_PROFILE = "profile"

        /** Aus der sichtbaren App aufrufen: ein Dienst vom Typ „location“ darf nur aus dem Vordergrund starten. */
        fun send(context: Context, action: String, profile: RecordingProfile? = null) {
            val intent = Intent(context, RecordingService::class.java).setAction(action)
            profile?.let { intent.putExtra(EXTRA_PROFILE, it.name) }
            // Start/Fortsetzen braucht startForegroundService; Pause/Weiter/Stopp gehen an den laufenden Dienst.
            if (action == ACTION_START || action == ACTION_RESTORE) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }
    }
}

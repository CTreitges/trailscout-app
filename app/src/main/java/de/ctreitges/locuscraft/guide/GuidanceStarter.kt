package de.ctreitges.locuscraft.guide

import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.navigation.GuidanceTarget
import de.ctreitges.locuscraft.routing.BRouterEngine
import de.ctreitges.locuscraft.routing.RouteMatch
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.files.RoutingFiles
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Navigation bzw. „Track folgen“ starten: braucht den genauen Standort (wie die Aufzeichnung), sonst erst fragen.
 * Aus MainActivity herausgelöst (Todo 01a23197-02b7). Fragen und Begründen übernimmt FirstRunSteps, das danach
 * [onPermission] aufruft.
 */
class GuidanceStarter(
    private val activity: ComponentActivity,
    private val location: LocationController,
    private val trackPoints: suspend (trackId: Long) -> List<TrackPointEntity>,
    private val onMessage: (String?) -> Unit,
    /** Fehlende Erlaubnisse klären; ist alles da, kommt [onPermission] sofort. */
    private val askPermissions: () -> Unit,
    /** Meldung, die zu den App-Einstellungen führt. */
    private val onNeedsSettings: (String) -> Unit = onMessage,
    /** Meldung, die mit der Navigation endet. */
    private val onWhileGuided: (String) -> Unit = onMessage,
    /** Nach dem Start des Dienstes, bei Route und Track gleich: Planer weglegen, Markierung weg. */
    private val onStarted: () -> Unit,
) {
    /** Navigation bzw. Track folgen, das auf die Standort-Erlaubnis wartet; übersteht das Drehen. */
    private val waiting = ViewModelProvider(activity)[WaitingTarget::class.java]

    /** Läuft schon eine Navigation, erst fragen (map-screen.md §2.3). */
    internal val replace = NavigationReplace(running = { NavigationHub.state.value?.view?.finished == false }, waiting.question, begin = ::startNow)

    /** Liefert true, wenn es wirklich losgeht. */
    fun onPermission(): Boolean {
        val target = waiting.target
        waiting.target = null
        val next = afterPermission(location.access, hasTarget = target != null)
        when (next) {
            AfterPermission.BEGIN -> target?.let(::begin)
            AfterPermission.TAP_AGAIN -> onMessage(activity.getString(R.string.nav_tap_again))
            AfterPermission.NEEDS_PRECISE -> onNeedsSettings(activity.getString(R.string.nav_needs_precise))
            AfterPermission.DENIED -> location.onDenied()
        }
        return next == AfterPermission.BEGIN
    }

    fun start(target: GuidanceTarget) = replace.start(target)

    private fun startNow(target: GuidanceTarget) {
        onMessage(null)
        waiting.target = target
        askPermissions()
    }

    /** Dienst starten; die Karte folgt dem Standort. */
    private fun begin(target: GuidanceTarget) {
        try {
            NavigationService.start(activity, target)
        } catch (e: IllegalStateException) { // ForegroundServiceStartNotAllowedException
            Log.w(TAG, "Navigation nicht gestartet", e)
            return
        }
        onStarted()
        location.follow()
        waiting.silent?.takeIf { it.first === target }?.let { onWhileGuided(activity.getString(it.second.text())) }
        waiting.silent = null
    }

    /** Track, dessen Weg gerade nachgerechnet wird: solange steht „Führung wird vorbereitet“ mit „Abbrechen“ da. */
    internal var preparing by mutableStateOf<TrackEntity?>(null)
        private set
    private var attempt: SavedLineGuidance? = null
    private var job: Job? = null

    /**
     * „Track folgen“, [reversed] = vom Ende zum Anfang („Zurück zum Start“ auch bei der laufenden Aufzeichnung). Lässt
     * sich der Weg nachrechnen, mit Abbiege-Ansagen; sonst nennt eine Meldung den Grund.
     */
    fun followTrack(track: TrackEntity, reversed: Boolean = false) {
        cancelPreparing()
        val current = SavedLineGuidance(::compute) { engine?.cancel() }
        attempt = current
        preparing = track
        job = activity.lifecycleScope.launch {
            val result = try {
                val points = trackPoints(track.id).map { GeoPoint(it.lat, it.lon) }
                val name = if (reversed) activity.getString(R.string.lib_reversed_name, track.name) else track.name
                withContext(Dispatchers.Default) { current.prepare(name, points, track.activity, reversed) }
            } finally {
                if (attempt === current) {
                    preparing = null
                    attempt = null
                }
            }
            when (result) {
                is LineStart.Ready -> {
                    waiting.silent = result.silent?.let { result.target to it }
                    start(result.target)
                }
                LineStart.TooShort -> onMessage(activity.getString(R.string.nav_track_too_short))
                LineStart.Cancelled -> Unit
            }
        }
    }

    /** „Abbrechen“ und Ende der Activity: nichts starten, die Rechnung sofort beenden. */
    fun cancelPreparing() {
        attempt?.cancel()
        attempt = null
        preparing = null
        job?.cancel()
    }

    @Volatile private var engine: BRouterEngine? = null

    /** Fehler beim Einrichten der Engine (Profile kopieren) als Ergebnis, nicht als Absturz. */
    private fun compute(points: List<GeoPoint>, profile: RoutingProfile): RouteResult = try {
        (engine ?: RoutingFiles.engine(activity).also { engine = it }).route(points, profile)
    } catch (e: Exception) {
        Log.w(TAG, "Weg nicht nachgerechnet", e)
        RouteResult.Failed(e.message ?: e.toString())
    }

    private companion object {
        const val TAG = "GuidanceStarter"
    }
}

/**
 * Nur im Speicher statt im Bundle: Ein Track hat zu viele Punkte dafür. Beendet Android die App während der Frage, ist das
 * Ziel deshalb weg ([AfterPermission.TAP_AGAIN]).
 */
class WaitingTarget : ViewModel() {
    var target: GuidanceTarget? = null
    val question = NavigationReplace.Question()

    /** Ziel ohne Abbiege-Ansagen und warum: Die Meldung kommt, wenn genau diese Führung beginnt, auch nach dem Drehen. */
    var silent: Pair<GuidanceTarget, RouteMatch.Reason>? = null
}

/** Was nach der Antwort im Erlaubnis-Dialog geschieht. */
internal enum class AfterPermission { BEGIN, TAP_AGAIN, NEEDS_PRECISE, DENIED }

/**
 * [hasTarget] false: das wartende Ziel ist weg, weil Android die App während des Dialogs beendet hat — das Ergebnis
 * kommt dann in der neuen Activity ohne Ziel an (Todo 01a23666-b7ce; beim Drehen bleibt es, [WaitingTarget]).
 */
internal fun afterPermission(access: LocationAccess, hasTarget: Boolean): AfterPermission = when (access) {
    LocationAccess.PRECISE -> if (hasTarget) AfterPermission.BEGIN else AfterPermission.TAP_AGAIN
    LocationAccess.APPROXIMATE -> AfterPermission.NEEDS_PRECISE
    LocationAccess.NONE -> AfterPermission.DENIED
}

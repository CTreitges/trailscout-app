package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.planner.OffRoad
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.Planner
import de.ctreitges.locuscraft.planner.RoundDirection
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.planner.RoundWish
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.routing.files.TileDownload
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Warum es keine Runde gibt (der Text dazu kommt aus `strings.xml`). */
enum class RoundProblem { NO_LOCATION, NO_FIT, START_TOO_FAR, TIMEOUT, FAILED }

/** Zustand der Rundtour-Leiste. */
sealed interface RoundState {
    data object Choosing : RoundState

    data object Searching : RoundState

    /** [gapM] = Entfernung zum nächsten Weg, nur bei [RoundProblem.START_TOO_FAR]. */
    data class Failed(val problem: RoundProblem, val gapM: Int = 0) : RoundState

    data class NeedTiles(val tiles: List<String>, val broken: Boolean) : RoundState
}

/**
 * „Rundtour“: Wunsch wählen (Start, Länge, Richtung), suchen, das Ergebnis als normalen Plan an den Planer geben. Danach
 * merkt er sich den Wunsch, damit „Andere Runde“ weitersuchen kann, solange der Plan noch genau die Runde ist.
 */
class RoundTripController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val planner: PlannerController,
    private val routing: RoutingData,
    /** Letzte bekannte Position für „Start: dein Standort“. */
    private val here: () -> GeoPoint?,
    private val hint: StartHint,
    private val showPlan: (route: List<GeoPoint>, offRoad: List<OffRoad>, plan: RoutePlan?) -> Unit,
) {
    var active by mutableStateOf(false)
        private set
    var profile by mutableStateOf(RoutingProfile.HIKING)
        private set
    var lengthM by mutableStateOf(DEFAULT_HIKING_M)
        private set

    /** null = „egal“. */
    var direction by mutableStateOf<RoundDirection?>(null)
        private set

    /** Auf der Karte angetippter Start; null = der eigene Standort. */
    var mapStart by mutableStateOf<GeoPoint?>(null)
        private set
    var state by mutableStateOf<RoundState>(RoundState.Choosing)
        private set

    private var lastStart by mutableStateOf<GeoPoint?>(null)

    /** Wo die gesuchte Runde beginnt, auch nach einer Suche ohne Ergebnis; null = es wird nur gewählt oder ist zu. */
    val searchStart: GeoPoint? get() = lastStart.takeIf { active && state != RoundState.Choosing }

    /** „Andere Runde“ wird gesucht; die gezeigte Runde bleibt solange stehen. */
    var searchingAnother by mutableStateOf(false)
        private set

    /** Wunsch für „Andere Runde“ und der Plan, zu dem er gehört. */
    private var next by mutableStateOf<RoundWish?>(null)
    private var shownPlan by mutableStateOf<RoutePlan?>(null)

    /** Zählt Suchen; eine Suche mit altem Stand hört auf und ihr Ergebnis gilt nicht mehr. Der Hintergrund liest mit. */
    @Volatile
    private var generation = 0
    private val loadQueue = ArrayDeque<String>()

    init {
        planner.cancelOtherSearch = ::cancelSearch
    }

    /** „Andere Runde“ anbieten: nur, solange der Planer genau die gefundene Runde zeigt. */
    val offersAnother: Boolean get() = next != null && planner.active && !planner.canUndo && showsRound()

    private fun showsRound() = planner.plan.copy(selected = null) == shownPlan

    fun open() {
        if (active) return
        active = true
        state = RoundState.Choosing
        routing.clearMessage()
        render()
    }

    fun close() {
        if (!active) return
        leave()
        showPlan(emptyList(), emptyList(), null)
    }

    private fun leave() {
        cancelSearch()
        if (loadQueue.isNotEmpty() || state is RoundState.NeedTiles) endOwnLoad()
        active = false
        mapStart = null
        state = RoundState.Choosing
    }

    fun chooseProfile(profile: RoutingProfile) = change {
        this.profile = profile
        if (lengthM !in lengths(profile)) lengthM = if (profile == RoutingProfile.BIKE) DEFAULT_BIKE_M else DEFAULT_HIKING_M
    }

    fun chooseLength(meters: Int) = change { lengthM = meters }

    fun chooseDirection(direction: RoundDirection?) = change { this.direction = direction }

    fun startHere() = change { mapStart = null }

    /** Tippen auf die Karte setzt den Start; ist etwas aufgeklappt, klappt es nur das zu. Während der Suche tut es nichts. */
    fun tapMap(point: GeoPoint, closePanel: (() -> Unit)?) {
        when {
            closePanel != null -> closePanel()
            state != RoundState.Searching -> change { mapStart = point }
        }
    }

    /** Neuer Wunsch: Die alte Meldung gilt nicht mehr. */
    private fun change(choice: () -> Unit) {
        cancelSearch()
        if (state is RoundState.NeedTiles) endOwnLoad()
        choice()
        state = RoundState.Choosing
        render()
    }

    fun search() {
        val start = mapStart ?: here()
        if (start == null) {
            state = RoundState.Failed(RoundProblem.NO_LOCATION)
            return
        }
        if (mapStart == null) hint.show(start) else hint.clear()
        lastStart = start
        val wish = RoundWish(start, profile, lengthM, direction)
        state = RoundState.Searching
        find(wish) { result ->
            when (result) {
                is RoundResult.Found -> {
                    leave()
                    show(wish, result)
                }
                RoundResult.NoFit -> state = RoundState.Failed(RoundProblem.NO_FIT)
                is RoundResult.StartTooFar -> state = RoundState.Failed(RoundProblem.START_TOO_FAR, result.gapM)
                is RoundResult.Failed -> state = stateOf(result.result, start)
            }
        }
    }

    private fun stateOf(result: RouteResult, start: GeoPoint): RoundState = when (result) {
        is RouteResult.MissingTiles, is RouteResult.BrokenTiles -> {
            val need = Planner.stateOf(result, RoutePlan(listOf(start))) as PlanState.NeedTiles
            RoundState.NeedTiles(need.tiles, need.broken)
        }
        is RouteResult.NoRoute -> RoundState.Failed(RoundProblem.NO_FIT)
        RouteResult.Timeout -> RoundState.Failed(RoundProblem.TIMEOUT)
        RouteResult.Cancelled -> RoundState.Choosing
        else -> RoundState.Failed(RoundProblem.FAILED)
    }

    /** „Andere Runde“: derselbe Wunsch, eine andere Strecke. Gelingt das nicht, bleibt die gezeigte Runde stehen. */
    fun another() {
        val wish = next ?: return
        if (!offersAnother || searchingAnother) return
        planner.tell(null)
        searchingAnother = true
        find(wish, stillWanted = { planner.active && showsRound() }) { result ->
            searchingAnother = false
            if (!planner.active || !showsRound()) return@find
            when (result) {
                is RoundResult.Found -> show(wish, result)
                is RoundResult.Failed -> when (result.result) {
                    RouteResult.Cancelled -> Unit
                    RouteResult.Timeout -> planner.tell(context.getString(R.string.rtui_no_other_round_timeout))
                    is RouteResult.MissingTiles -> planner.tell(context.getString(R.string.rtui_no_other_round_tiles))
                    else -> planner.tell(context.getString(R.string.rtui_no_other_round))
                }
                else -> planner.tell(context.getString(R.string.rtui_no_other_round))
            }
        }
    }

    private fun show(wish: RoundWish, found: RoundResult.Found) {
        planner.show(found.plan, found.ready)
        next = wish.another(found)
        shownPlan = found.plan
    }

    private fun find(wish: RoundWish, stillWanted: () -> Boolean = { true }, onResult: (RoundResult) -> Unit) {
        val gen = ++generation
        val loaded = routing.loaded.keys
        scope.launch {
            val result = planner.calculate(owner = this@RoundTripController) { it.roundTrip(wish, loaded) { gen != generation || !stillWanted() } }
            if (gen == generation) onResult(result)
        }
    }

    /** „Abbrechen“ während der Suche: zurück zur Auswahl bzw. zur gezeigten Runde. */
    fun cancelSearch() {
        if (state != RoundState.Searching && !searchingAnother) return
        generation++
        planner.cancelCalculation(owner = this)
        searchingAnother = false
        if (state == RoundState.Searching) state = RoundState.Choosing
    }

    /** Fehlende Routing-Daten nacheinander laden, danach gleich suchen; scheitert ein Download, steht seine Meldung da. */
    fun loadTiles() {
        val need = state as? RoundState.NeedTiles ?: return
        routing.clearMessage()
        loadQueue.clear()
        loadQueue += Planner.tilesToLoad(PlanState.NeedTiles(need.tiles, need.broken), routing.loaded.keys)
        loadNext()
    }

    private fun loadNext() {
        val name = loadQueue.removeFirstOrNull() ?: return search()
        routing.download(name, DownloadOwner.ROUND) { result ->
            val need = state
            if (result !is TileDownload.Done || !active || need !is RoundState.NeedTiles) {
                loadQueue.clear()
                return@download
            }
            // Scheitert das nächste, lädt der nächste Tipp nur noch den Rest (wie `PlannerController.loadNext`).
            if (loadQueue.isNotEmpty()) state = need.copy(tiles = loadQueue.toList())
            loadNext()
        }
    }

    /** Ein Download aus den Einstellungen läuft weiter. */
    private fun endOwnLoad() {
        loadQueue.clear()
        routing.cancelOwn(DownloadOwner.ROUND)
    }

    /** „Abbrechen“ neben dem Fortschritt. */
    fun cancelLoad() {
        loadQueue.clear()
        routing.cancel()
    }

    /** Routing-Daten anderswo (Einstellungen) geladen: Fehlt nichts mehr, ist die Meldung hinfällig. */
    fun onTilesChanged() {
        val need = state as? RoundState.NeedTiles ?: return
        val idle = routing.progress == null && loadQueue.isEmpty()
        if (active && idle && !need.broken && need.tiles.all { it in routing.loaded }) state = RoundState.Choosing
    }

    /** Activity endet: nicht weiterrechnen. */
    fun stop() = cancelSearch()

    /** Nur der angetippte Start; den eigenen Standort zeigt schon der Pfeil. */
    private fun render() = showPlan(emptyList(), emptyList(), mapStart?.let { RoutePlan(listOf(it)) })

    fun view() = RoundView(profile, lengthM, direction, mapStart != null, state, routing.progress, routing.message)

    /** Auswahl und „Andere Runde“ überstehen Drehen und Prozessende; eine laufende Suche beginnt der Nutzer neu. */
    fun saveState(out: Bundle) {
        out.putBoolean(KEY_ACTIVE, active)
        out.putBundle(KEY_WISH, bundle(profile, lengthM, direction, mapStart))
        next?.takeIf { showsRound() }?.let {
            out.putBundle(KEY_NEXT, bundle(it.profile, it.lengthM, it.direction, it.start).apply { putIntArray(KEY_SHOWN, it.shown.toIntArray()) })
        }
    }

    /** Nach dem Planer aufrufen: Zu dessen Plan gehört die gemerkte Runde. */
    fun restoreState(saved: Bundle?) {
        saved?.getBundle(KEY_WISH)?.let {
            profile = it.profile()
            lengthM = it.getInt(KEY_LENGTH).takeIf { m -> m in lengths(profile) } ?: lengthM
            direction = it.direction()
            mapStart = it.start()
        }
        saved?.getBundle(KEY_NEXT)?.let {
            val start = it.start() ?: return@let
            next = RoundWish(start, it.profile(), it.getInt(KEY_LENGTH), it.direction(), it.getIntArray(KEY_SHOWN).orEmpty().toSet())
            shownPlan = planner.plan
        }
        if (saved?.getBoolean(KEY_ACTIVE) == true) open()
    }

    private fun bundle(profile: RoutingProfile, lengthM: Int, direction: RoundDirection?, start: GeoPoint?) = Bundle().apply {
        putString(KEY_PROFILE, profile.name)
        putInt(KEY_LENGTH, lengthM)
        putString(KEY_DIRECTION, direction?.name)
        start?.let { putDoubleArray(KEY_START, doubleArrayOf(it.lat, it.lon)) }
    }

    private fun Bundle.profile() = RoutingProfile.entries.firstOrNull { it.name == getString(KEY_PROFILE) } ?: RoutingProfile.HIKING

    private fun Bundle.direction() = RoundDirection.entries.firstOrNull { it.name == getString(KEY_DIRECTION) }

    private fun Bundle.start() = getDoubleArray(KEY_START)?.takeIf { it.size == 2 }?.let { GeoPoint(it[0], it[1]) }

    private fun IntArray?.orEmpty() = this ?: IntArray(0)

    companion object {
        const val DEFAULT_HIKING_M = 10_000
        const val DEFAULT_BIKE_M = 30_000

        fun lengths(profile: RoutingProfile): List<Int> =
            if (profile == RoutingProfile.BIKE) listOf(15_000, 30_000, 50_000) else listOf(5_000, 10_000, 15_000, 20_000)

        private const val KEY_ACTIVE = "round.active"
        private const val KEY_WISH = "round.wish"
        private const val KEY_NEXT = "round.next"
        private const val KEY_SHOWN = "shown"
        private const val KEY_PROFILE = "profile"
        private const val KEY_LENGTH = "length"
        private const val KEY_DIRECTION = "direction"
        private const val KEY_START = "start"
    }
}

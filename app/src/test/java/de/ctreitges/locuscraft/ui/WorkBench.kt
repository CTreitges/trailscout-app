package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.test.core.app.ApplicationProvider
import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.map.MapArea
import de.ctreitges.locuscraft.offline.MapPlace
import de.ctreitges.locuscraft.offline.NearbyAccess
import de.ctreitges.locuscraft.offline.NearbyCoverage
import de.ctreitges.locuscraft.offline.NearbyKind
import de.ctreitges.locuscraft.offline.NearbyPlace
import de.ctreitges.locuscraft.offline.NearbyResult
import de.ctreitges.locuscraft.offline.PlaceKind
import de.ctreitges.locuscraft.points.FakeParkingPoints
import de.ctreitges.locuscraft.points.ParkingSpot
import de.ctreitges.locuscraft.planner.OffRoad
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.planner.RoundWish
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.routing.files.TileDownloader
import de.ctreitges.locuscraft.search.Place
import de.ctreitges.locuscraft.search.SearchResult
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import java.io.File
import java.nio.file.Files

/** Rechnet nichts, sondern gibt vorbereitete Ergebnisse zurück; merkt sich, wonach gefragt wurde. */
internal class FakeCalculator : RouteCalculator {
    val planned = mutableListOf<RoutePlan>()
    val wishes = mutableListOf<RoundWish>()
    val rounds = ArrayDeque<RoundResult>()
    val others = ArrayDeque<OtherRoute>()
    var cancels = 0

    /** 2 km (bei weiten Punkten mehr) und je Variante 1 km dazu, damit am Text zu sehen ist, welche Strecke gerade gilt. */
    override fun route(plan: RoutePlan): RouteResult {
        planned += plan
        val shortest = maxOf(2_000, (TrackStats.lengthMeters(plan.points) * 1.1).toInt())
        return RouteResult.Success(sampleRoute(plan, shortest + 1_000 * plan.alternative))
    }

    override fun otherRoute(shown: Route, alternative: Int, isCancelled: () -> Boolean): OtherRoute =
        if (isCancelled()) OtherRoute.Failed(RouteResult.Cancelled) else others.removeFirst()

    override fun roundTrip(wish: RoundWish, loaded: Set<String>, isCancelled: () -> Boolean): RoundResult {
        if (isCancelled()) return RoundResult.Failed(RouteResult.Cancelled)
        wishes += wish
        return rounds.removeFirst()
    }

    override fun cancel() {
        cancels++
    }
}

/** Linie durch die Punkte von [plan], mit einem Abstecher am Start auf [lengthM] verlängert: Der Planer misst sie selbst. */
internal fun sampleRoute(plan: RoutePlan, lengthM: Int): Route {
    val detour = (lengthM - TrackStats.lengthMeters(plan.points)) / 2
    require(detour > 0) { "Punkte liegen weiter auseinander als $lengthM m" }
    val start = plan.points.first()
    val line = listOf(start, GeoPoint(start.lat + detour / 111_195, start.lon)) + plan.points
    return Route(
        plan.profile, plan.points, line.map { RoutePoint(it.lat, it.lon, 400.0) },
        lengthM = lengthM, durationS = lengthM, ascentM = 70, hints = emptyList(),
    )
}

/** Eine gefundene Runde ab [start] mit zwei Zwischenpunkten; [direction] unterscheidet die Runden. */
internal fun sampleRound(start: GeoPoint, lengthM: Int, direction: Int): RoundResult.Found {
    val shift = direction / 100_000.0
    val plan = RoutePlan(listOf(start, GeoPoint(start.lat + 0.01 + shift, start.lon), GeoPoint(start.lat, start.lon + 0.01 + shift), start))
    return RoundResult.Found(plan, PlanState.Ready(sampleRoute(plan, lengthM), emptyList()), repeatedShare = 0.0, directionDeg = direction)
}

/** Der Standort ist immer frisch. */
internal fun noHint() = StartHint(ApplicationProvider.getApplicationContext<Context>().resources, { null }, { null }, { false }, StartNotes()) {}

/** Was zuletzt auf der Ebene des Planers gezeichnet wurde. */
internal data class Drawn(val route: List<GeoPoint>, val offRoad: List<OffRoad>, val plan: RoutePlan?) {
    val marks: List<GeoPoint> get() = plan?.points.orEmpty()
}

/**
 * Planer, Rundtour, Messen, Ziel-Leiste, Ortssuche, „In der Nähe“ und Zurück-Taste so verbunden wie in `MainActivity`,
 * `MainScreen`, `MainMenus` und `FindOverlay`, mit nachgestellter Engine und einem Ort ([PLACE]) auf der Karte. Suchen
 * laufen erst weiter, wenn der Test [finish] ruft; so ist auch der Zustand während der Suche prüfbar.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class WorkBench(
    val calculator: FakeCalculator = FakeCalculator(),
    private val tileDir: File = tileDir("E5_N50"),
    private val downloader: (File) -> TileDownloader = { dir -> TileDownloader(dir, urlFor = { error("kein Netz im Test") }) },
    saved: Bundle? = null,
    private val io: CoroutineDispatcher = Dispatchers.Unconfined,
    /** Meldungen und Start-Hinweise überstehen das Drehen wie in [KeptMessages]. */
    val messages: MapMessages = MapMessages(ApplicationProvider.getApplicationContext<Context>().resources),
    private val startNotes: StartNotes = StartNotes(),
) {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(UnconfinedTestDispatcher(scheduler))

    var here by mutableStateOf<GeoPoint?>(HERE)
    /** Genauigkeit und Uhrzeit von [here]. */
    var accuracyM = 8f
    var fixTime = FIX_TIME
    /** Die Position von [FIX_TIME] ist inzwischen alt; eine spätere ist frisch. */
    var old = false
    /** Meldung, die gerade auf der Karte steht. */
    var shown: ShownNotice? = null
        private set
    val startHint = StartHint(context.resources, { here?.let { LocationFix(it, accuracyM, fixTime) } }, { fixTime }, { old && it == FIX_TIME }, startNotes, messages::sayStart)
    var recording by mutableStateOf<RecordingUi>(RecordingUi.Idle)
    var closePanel: (() -> Unit)? = null
    var drawn = Drawn(emptyList(), emptyList(), null)
        private set
    val called = mutableListOf<String>()

    /** Was die Karte ganz ins Bild holen sollte, in der Reihenfolge der Aufrufe. */
    val shownWhole = mutableListOf<List<GeoPoint>>()

    /** Freier Teil der Karte im Augenblick des letzten Aufrufs. */
    var wholeArea: MapArea? = null
        private set
    private var lineArea: MapArea? = null
    var mapReady by mutableStateOf(true)
    var navigating by mutableStateOf(false)

    /** Das Punkt-Formular steht offen. */
    var pointForm = false
    val shared = mutableListOf<ExportTarget>()
    val sharedAs = mutableListOf<GeoFormat>()

    val routing = RoutingData(context, scope, io = io, dir = tileDir, newDownloader = { downloader(tileDir) }, online = { true })
        .apply { load() }
    private val draw = { route: List<GeoPoint>, offRoad: List<OffRoad>, plan: RoutePlan? -> drawn = Drawn(route, offRoad, plan) }
    val planner = PlannerController(
        context, scope, routing,
        saveRoute = { _, _, _ -> 1L }, showPlan = draw, shareFile = { target, format -> shared += target; sharedAs += format },
        calculator = calculator, background = StandardTestDispatcher(scheduler), onMessage = { called += it },
    )
    val round = RoundTripController(context, scope, planner, routing, { here }, startHint, draw)
    val measure = MeasureController(draw)
    /** Stellen, für die sich das Punkt-Formular geöffnet hätte. */
    val placed = mutableListOf<GeoPoint>()
    val crossMap = FakePlacingMap(HERE)
    val mapPoint = MapPointController(crossMap, clock = crossMap::now, onPlace = { placed += it })
    val coords = CoordinatesController(onMarked = { mapPoint.close() })
    val works = WorkSwitch(planner, round, measure, mapPoint, coords)
    val routeFromHere = RouteFromHere(planner, works, startHint)
    val parking = ParkingController(context.resources, CoroutineScope(Dispatchers.Unconfined), ParkingSpot(context), FakeParkingPoints(), onHidden = {})
    private val direct = CoroutineScope(Dispatchers.Unconfined)
    val search = SearchController(
        direct, { SearchResult.Hits(emptyList()) }, io = Dispatchers.Unconfined,
        places = fakeMapPlaces(listOf(MapPlace(PLACE_NAME, PlaceKind.TOWN, PLACE)), HERE),
    )
    val nearby = NearbyController(
        direct,
        read = { _, _, _, _ ->
            val place = NearbyPlace(PLACE_NAME, NearbyKind.FOOD, "cafe", PLACE, 1_600.0, 45.0, NearbyAccess.UNKNOWN)
            NearbyResult(listOf(place), NearbyCoverage.COMPLETE, emptyList())
        },
        maps = { listOf(File("/karten/test.map")) }, here = { here }, isOld = { false }, io = Dispatchers.Unconfined,
    )

    init {
        planner.restoreState(saved)
        round.restoreState(saved)
        measure.restoreState(saved)
    }

    /** Alles Angestoßene zu Ende rechnen. */
    fun finish() = scheduler.advanceUntilIdle()

    /** Drehen oder andere Kartenart: die alte Activity sichert und hört auf, die neue stellt her; Meldungen und Standort bleiben. */
    fun rotated(): WorkBench {
        val out = Bundle()
        planner.saveState(out)
        round.saveState(out)
        measure.saveState(out)
        round.stop()
        planner.stop()
        return WorkBench(calculator, tileDir, downloader, out, io, messages, startNotes).also {
            it.here = here
            it.accuracyM = accuracyM
            it.fixTime = fixTime
            it.old = old
        }
    }

    /** Navigation beginnt wie in `MainActivity` (GuidanceStarter). */
    fun startNavigation() {
        planner.suspendForNavigation()
        coords.startNavigation()
        mapPoint.close()
    }

    /** Navigation zu Ende wie in `MainScreen`. */
    fun endNavigation() = planner.resumeAfterNavigation()

    /** Menü „Route planen“ wie in `MainMenus`. */
    fun planRoute() = works.toPlanner { planFromMenu(coords, planner, here, startHint) }

    /** „Im Planer öffnen“ in der Bibliothek wie in `MainOverlays.openInPlanner`. */
    fun openInPlanner(points: List<GeoPoint>) = works.toPlanner {
        coords.clearTarget()
        planner.openLine(points, RoutingProfile.HIKING)
    }

    private fun closeFind() {
        nearby.close()
        search.close()
    }

    /** „Route hierher“ an einem Treffer wie in `FindOverlay`. */
    private fun routeToFound(place: Place) = routeToPlace(place.point, place.name, coords, routeFromHere, here) {
        closeFind()
        messages.say(null)
    }

    /** Langes Tippen wie in `MainActivity.listenForPointTaps`. */
    fun longPress(point: GeoPoint) = mapPoint.longPress(point, planning = works.active)

    /** Zurück-Taste mit derselben Reihenfolge wie in `MainScreen` ([backTarget]). */
    @Composable
    private fun BackKeys() {
        val back = backTarget(
            BackState(
                nearby = nearby.isOpen, search = search.open, mapPoint = mapPoint.active, target = coords.target != null,
                otherWork = works.otherShown, planner = planner.active, plannerForm = planner.saving,
                plannerFormShown = planner.showsSaveScreen, plannerPoint = planner.plan.selected != null,
            ),
        )
        BackHandler(enabled = back != null) {
            when (back) {
                BackTarget.NEARBY -> nearby.back()
                BackTarget.SEARCH -> search.close()
                BackTarget.MAP_POINT -> mapPoint.cancel()
                BackTarget.TARGET -> coords.clearTarget()
                BackTarget.OTHER_WORK -> works.backFromOther()
                BackTarget.PLANNER_FORM -> planner.saving = false
                BackTarget.PLANNER_POINT -> planner.deselect()
                BackTarget.PLANNER -> planner.requestClose()
                else -> Unit
            }
        }
    }

    @Composable
    private fun Find() {
        val places = PlaceActions(onShow = {}, onRoute = ::routeToFound, onSave = {})
        ScreenOverlay {
            if (nearby.isOpen) {
                NearbyScreen(nearby, locationAllowed = true, places, NearbyActions({}, {}))
            } else {
                SearchScreen(search, { here }, places, onNearby = nearby::show, onEnterCoordinates = {})
            }
        }
    }

    /** Tippen auf die Karte, Vorrang wie in `MainActivity.listenForPointTaps`. */
    fun tapMap(point: GeoPoint) = when {
        mapPoint.tapMap(closePanel) -> Unit
        coords.target != null -> Unit
        planner.active -> planner.tapMap(point, null, closePanel)
        measure.active -> measure.tapMap(point, closePanel)
        else -> round.tapMap(point, closePanel)
    }

    @Composable
    fun Screen(insets: PaddingValues = PaddingValues()) {
        val context = LocalContext.current
        val overlay = search.open || nearby.isOpen
        BackKeys()
        LaunchedEffect(coords.held, planner.active, planner.plan.points) { settleHeldTarget(coords, planner) }
        SettleStartHint(startHint, planner, round)
        LaunchedEffect(works.active) { if (!works.active) coords.comeBack() }
        MapScreen(
            mapView = remember { View(context) },
            state = MapScreenState(hasMap = true, message = messages.shown(NoticeConditions()).also { shown = it }?.message, follow = FollowState.OFF, recording = recording),
            actions = MapScreenActions({}, {}, {}, {}, onPauseResume = { called += "Pause" }, onStop = { called += "Stopp" }),
            modifier = if (overlay) Modifier.clearAndSetSemantics {} else Modifier,
            onTop = !overlay,
            work = if (mapPoint.active) mapPointWork(mapPoint, planning = works.active) else targetWork(
                coords, planner, routeFromHere, navigating = navigating, here = { here }, onUsed = { messages.say(null) }, onSavePoint = { _, _ -> }, onDirection = { _, _ -> },
                toPlanner = works::toPlanner,
            ) ?: works.openWork(
                routing,
                planner.actions({ here }, startHint).copy(
                    onAnotherRound = round::another,
                    onCancelSearch = {
                        planner.cancelSearch()
                        round.cancelSearch()
                    },
                ),
            ),
            onOpenPanel = { closePanel = it },
            onLineArea = { lineArea = it },
            insets = insets,
        )
        ShowWholeRoute(planner, mapPoint, mapReady, navigating, pointForm = { pointForm }) {
            shownWhole += it
            wholeArea = lineArea
        }
        if (overlay) Find()
        PlannerDialogs(planner)
        WorkSwitchDialog(works)
        RouteFromHereDialog(routeFromHere)
    }

    companion object {
        val HERE = GeoPoint(50.3434, 6.9524)
        const val FIX_TIME = 1_764_610_330_000L
        const val PLACE_NAME = "Adenau"
        val PLACE = GeoPoint(50.352, 6.97)

        /** Ordner mit geladenen Routing-Kacheln [names]. */
        fun tileDir(vararg names: String): File =
            Files.createTempDirectory("tiles").toFile().apply { names.forEach { File(this, "$it.rd5").writeText("x") } }
    }
}

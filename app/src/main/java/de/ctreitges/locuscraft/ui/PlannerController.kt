package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.area.BrokenRouteNotes
import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.planner.OffRoad
import de.ctreitges.locuscraft.planner.PlanFormat
import de.ctreitges.locuscraft.planner.PlanHistory
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.Planner
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.planner.RouteSaving
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.recording.SaveForm
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.routing.files.TileDownload
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Routenplaner: offen oder zu, der Plan (Punkte, Profil, gewählter Punkt), der Rechenzustand und die Dialoge
 * (Speichern, Teilen, Beenden). Rechnet im Hintergrund mit einer Engine nacheinander: vor jeder neuen Berechnung wird
 * die laufende abgebrochen (Checkpoint Teil 1→2, Profil-Cache der Engine hat einen Platz). Fehlende Routing-Daten
 * bestimmt er vor dem Rechnen und lädt sie über [RoutingData] (Checkpoint Teil 2→3).
 */
class PlannerController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val routing: RoutingData,
    /** Route in den Ordner legen (`LibraryDao.saveRoute`). */
    private val saveRoute: suspend (folder: String, track: TrackEntity, points: List<TrackPointEntity>) -> Long,
    /** Zeigt Linie, Luftlinien und Planerpunkte auf der Karte (`MapLayers.showPlan`); Plan null = nichts. */
    private val showPlan: (route: List<GeoPoint>, offRoad: List<OffRoad>, plan: RoutePlan?) -> Unit,
    private val shareFile: (ExportTarget, GeoFormat) -> Unit,
    calculator: RouteCalculator = BRouterCalculator(context),
    private val background: CoroutineDispatcher = Dispatchers.Default,
    /** Merkt sich kaputte Offline-Routen für das Blatt „Daten für diese Gegend“. */
    brokenRoutes: BrokenRouteNotes = brokenRouteNotes(context),
    private val onMessage: (String) -> Unit,
) {
    var active by mutableStateOf(false)
        private set

    /** Plan mit seinen früheren Ständen; jede Änderung läuft über `change`, sonst fehlt sie in „Rückgängig“. */
    private var history by mutableStateOf(PlanHistory())
    val plan: RoutePlan get() = history.plan

    /** Wo die geplante Route beginnt, auch für eine Navigation weggelegt; null = kein Plan. */
    val routeStart: GeoPoint? get() = plan.points.firstOrNull()
    val canUndo: Boolean get() = history.canUndo
    val undoSteps: Int get() = history.steps
    var state by mutableStateOf<PlanState>(PlanState.Idle)
        private set
    private val savingState = mutableStateOf(false)
    private val sharingState = mutableStateOf(false)

    /** Speichern-Formular offen; gespeichert wird die Strecke, die beim Öffnen zu sehen war. */
    var saving: Boolean
        get() = savingState.value
        set(open) {
            if (open) keepShownRoute()
            savingState.value = open
        }

    /** Formatwahl zum Teilen offen; auch hier gilt die gezeigte Strecke. */
    var sharing: Boolean
        get() = sharingState.value
        set(open) {
            if (open) keepShownRoute()
            shareWhenReady = null
            sharingState.value = open
        }

    /** Format, das gewählt wurde, während die Route nach dem Drehen noch einmal gerechnet wird; geteilt wird, sobald sie steht. */
    private var shareWhenReady: GeoFormat? = null

    /** Hält „Andere Runde“ an; setzt [RoundTripController]. */
    internal var cancelOtherSearch: () -> Unit = {}
    var confirmClose by mutableStateOf(false)
        private set

    /** Was nach dem Beenden kommt, wenn der Nutzer aus dem Planer woandershin will (Messen, Rundtour). */
    private var afterClose: (() -> Unit)? = null

    /** „Andere Strecke“ wird gesucht; die gezeigte Route bleibt solange stehen. */
    var searchingRoute by mutableStateOf(false)
        private set

    /** Hinweis in der Planer-Leiste (z. B. Standort unbekannt, Speichern fehlgeschlagen); verschwindet beim nächsten Schritt. */
    var notice by mutableStateOf<String?>(null)
        private set

    /** „Route hierher“ rechnet noch; ihr Ergebnis soll ganz auf die Karte. */
    private var showWhenReady = false

    /** Angeforderte Route, die einmal ganz auf die Karte soll (Linie und Planerpunkte); [wholeRouteShown] hakt sie ab. */
    var wholeRoute by mutableStateOf<List<GeoPoint>?>(null)
        private set

    /** Speichern-Formular zeigen (nur mit fertiger Route). */
    val showsSaveScreen: Boolean get() = saving && state is PlanState.Ready

    /** Route wird gerade in die Datenbank geschrieben. */
    var storing by mutableStateOf(false)
        private set

    private val calculator: RouteCalculator = NotingCalculator(calculator, brokenRoutes)
    private val engineLock = Mutex()
    private var job: Job? = null

    /** Zählt Berechnungen; ein Ergebnis mit altem Stand gilt nicht mehr. Der Hintergrund liest mit. */
    @Volatile
    private var generation = 0
    private val loadQueue = ArrayDeque<String>()

    fun open() {
        suspended = false
        active = true
        routing.clearMessage()
        render()
    }

    /** Stand für die Planer-Leiste; Fortschritt und Meldung des Ladens kommen aus [routing]. */
    fun view(routing: RoutingData) = PlannerView(plan, state, canUndo, routing.progress, routing.message, notice, storing, searchingRoute)

    /** Aktionen der Planer-Leiste; [location] = letzte bekannte Position für „Mein Standort als Start“, [hint] sagt, wenn sie alt ist. */
    fun actions(location: () -> GeoPoint?, hint: StartHint, onNavigate: (Route) -> Unit = {}) = PlannerActions(
        onProfile = ::setProfile,
        onUseLocation = {
            val here = location()
            if (here != null) {
                startAt(here)
                hint.show(here)
            } else {
                notice = context.getString(R.string.planner_no_location)
            }
        },
        onDeleteSelected = ::deleteSelected,
        onDeselect = ::deselect,
        onLoadTiles = ::loadTiles,
        onCancelLoad = ::cancelLoad,
        onSave = { saving = true },
        onShare = { sharing = true },
        onClose = ::requestClose,
        onUndo = ::undo,
        onReverse = ::reverse,
        onBackToStart = ::backToStart,
        onOtherRoute = ::otherRoute,
        onCancelSearch = ::cancelSearch,
        onNavigate = { (state as? PlanState.Ready)?.let { onNavigate(it.route) } },
    )

    /**
     * „Beenden“ bzw. Zurück: mit Punkten erst fragen (ungespeicherte Planung ginge verloren). [then] folgt nur, wenn
     * wirklich beendet wird. Ein Teilen, das noch auf die Route wartet, entfällt: Sonst läge sein Blatt über der Frage.
     */
    fun requestClose(then: (() -> Unit)? = null) {
        afterClose = then
        if (plan.points.isEmpty()) return close()
        keepShownRoute()
        sharing = false
        confirmClose = true
    }

    /** Der Nutzer entscheidet über die gezeigte Strecke: Keine Suche darf sie noch austauschen. */
    private fun keepShownRoute() {
        cancelSearch()
        cancelOtherSearch()
    }

    /** Rückfrage mit „Weiter planen“ beantwortet. */
    fun keepPlan() {
        afterClose = null
        confirmClose = false
    }

    /** Rückfrage mit „Speichern“ beantwortet. */
    fun saveInsteadOfClosing() {
        keepPlan()
        saving = true
    }

    /** Planer schließen und Plan verwerfen; das Profil bleibt für die nächste Planung. */
    fun close() {
        cancelCompute()
        generation++
        active = false
        suspended = false
        confirmClose = false
        saving = false
        sharing = false
        notice = null
        val next = afterClose
        afterClose = null
        loadQueue.clear()
        forgetWholeRoute()
        history = PlanHistory(RoutePlan(profile = plan.profile))
        state = PlanState.Idle
        render()
        next?.invoke()
    }

    private fun offerWholeRoute() {
        val ready = state as? PlanState.Ready ?: return
        showWhenReady = false
        wholeRoute = ready.route.points.map { GeoPoint(it.lat, it.lon) } + plan.points
    }

    /** Die Route ist gezeigt, oder die Navigation geht vor. */
    fun wholeRouteShown() {
        wholeRoute = null
    }

    /** Der Nutzer macht von Hand weiter: Die Karte bleibt, wo er sie hat. */
    private fun forgetWholeRoute() {
        showWhenReady = false
        wholeRoute = null
    }

    /** Fertige Rundtour als normalen Plan übernehmen; gerechnet ist sie schon. Ersetzt den bisherigen Plan. */
    fun show(plan: RoutePlan, ready: PlanState.Ready) {
        cancelCompute()
        generation++
        suspended = false
        active = true
        notice = null
        routing.clearMessage()
        loadQueue.clear()
        history = PlanHistory(plan)
        state = ready
        render()
        offerWholeRoute()
    }

    /** Hinweis in der Planer-Leiste zeigen; null räumt ihn weg. */
    fun tell(text: String?) {
        notice = text
    }

    /** „Andere Strecke“: dieselben Punkte auf einem anderen Weg; „Rückgängig“ bringt den bisherigen zurück. */
    fun otherRoute() {
        val shown = state as? PlanState.Ready ?: return
        if (searchingRoute || storing) return
        notice = null
        searchingRoute = true
        val chosen = plan.selected
        val gen = ++generation
        scope.launch {
            val result = calculate { it.otherRoute(shown.route, plan.alternative) { gen != generation } }
            if (gen != generation) return@launch
            searchingRoute = false
            when (result) {
                is OtherRoute.Found -> {
                    history = history.change(plan.copy(alternative = result.alternative))
                    Planner.stateOf(RouteResult.Success(result.route), plan)?.let { state = it }
                    render()
                    // Punkt seitdem gewählt: Der nächste Tipp verschiebt ihn, also bleibt die Karte stehen.
                    if (plan.selected == null || plan.selected == chosen) offerWholeRoute()
                }
                OtherRoute.None -> notice = context.getString(R.string.rtui_no_other_route)
                is OtherRoute.Failed -> notice = context.getString(
                    if (result.result == RouteResult.Timeout) R.string.rtui_other_route_timeout else R.string.rtui_other_route_failed,
                )
            }
        }
    }

    /** Suche nach „Andere Strecke“ abbrechen; die gezeigte Route bleibt. */
    fun cancelSearch() {
        if (!searchingRoute) return
        generation++
        cancelCompute()
    }

    /** Für wen die Engine gerade rechnet. */
    private var calculatingFor: Any? = null

    /** Eine Berechnung für [owner] im Hintergrund, nacheinander mit allen anderen. */
    internal suspend fun <T> calculate(owner: Any = this, run: (RouteCalculator) -> T): T = engineLock.withLock {
        calculatingFor = owner
        try {
            withContext(background) { run(calculator) }
        } finally {
            calculatingFor = null
        }
    }

    /** Hält nur eine Berechnung für [owner] an. Wartet dessen Suche noch, läuft die des Planers weiter. */
    internal fun cancelCalculation(owner: Any) {
        if (calculatingFor === owner) calculator.cancel()
    }

    /**
     * Tippen auf die Karte beim Planen; [index] = getroffener Planerpunkt. Ist in der Leiste etwas aufgeklappt
     * ([closePanel]), klappt Tippen nur das zu: Sonst entstünden Punkte, ohne dass der Hinweis dazu zu sehen ist.
     */
    fun tapMap(point: GeoPoint, index: Int?, closePanel: (() -> Unit)?) = when {
        closePanel != null -> closePanel()
        index != null -> select(index)
        else -> tap(point)
    }

    /** Tippen auf die Karte (nicht auf einen Planerpunkt). */
    fun tap(point: GeoPoint) = update(plan.tap(point))

    /** Tippen auf einen Planerpunkt: wählen bzw. Wahl aufheben. Von da an geht es von Hand weiter. */
    fun select(index: Int) {
        history = history.change(plan.select(index))
        forgetWholeRoute()
        render()
    }

    fun deselect() {
        history = history.change(plan.copy(selected = null))
        render()
    }

    /** Letzte Änderung an Punkten oder Fortbewegung zurücknehmen und neu rechnen. */
    fun undo() {
        if (!canUndo) return
        history = history.undo()
        notice = null
        forgetWholeRoute()
        compute()
        render()
    }

    fun reverse() = update(plan.reversed())

    fun backToStart() = update(plan.backToStart())

    fun deleteSelected() {
        plan.selected?.let { update(plan.delete(it)) }
    }

    fun startAt(point: GeoPoint) = update(plan.startAt(point))

    /** Eingegebene Koordinaten als Start: Planer öffnen (falls zu) und den Start setzen bzw. ersetzen. */
    fun useAsStart(point: GeoPoint) {
        if (!active) open()
        startAt(point)
    }

    /**
     * Eingegebene Koordinaten als Ziel (Regel: [RoutePlan.destinationAt]); ohne Punkte wird [here] der Start. Liegt der
     * Plan für die laufende Navigation weggelegt da („Neues Ziel“), beginnt der neue Weg [here] und nicht am alten
     * Start; die alten Punkte bringt „Rückgängig“ zurück.
     * false = kein Start möglich (kein Punkt, Standort unbekannt) — Planer bleibt, wie er war. [showWhole] = „Route
     * hierher“: Das Ergebnis kommt ganz ins Bild.
     */
    fun useAsDestination(point: GeoPoint, here: GeoPoint?, showWhole: Boolean = false): Boolean {
        val from = if (suspended && here != null) RoutePlan(profile = plan.profile) else plan
        val next = from.destinationAt(point, here) ?: return false
        if (!active) open()
        update(next, showWhole)
        return true
    }

    /** Neuer Weg von [here] nach [point], fertig ganz im Bild, egal was geplant war; das holt „Rückgängig“ zurück. Fragen muss der Aufrufer. */
    fun routeFrom(here: GeoPoint, point: GeoPoint) {
        if (!active) open()
        update(RoutePlan(listOf(here, point), plan.profile), showWhole = true)
    }

    /** Ziel zum eben gesetzten Start: Beide sind für „Rückgängig“ ein Schritt. */
    fun completeStart(destination: GeoPoint) {
        val next = plan.destinationAt(destination, from = null) ?: return
        history = history.undo()
        update(next)
    }

    fun setProfile(profile: RoutingProfile) {
        if (profile != plan.profile) update(plan.withProfile(profile), showWhole = showWhenReady || wholeRoute != null)
    }

    /** Gespeicherte Linie im Planer weiter bearbeiten; einen offenen Plan von vorher bringt „Rückgängig“ zurück. */
    fun openLine(points: List<GeoPoint>, profile: RoutingProfile) {
        if (!active) open()
        update(RoutePlan(points, profile))
    }

    /** Ganzen Plan auf einmal setzen: nach dem Drehen und für den Debug-Einstieg (Mengentest). */
    fun load(points: List<GeoPoint>, profile: RoutingProfile, alternative: Int = 0, showWhole: Boolean = false) {
        suspended = false
        active = true
        notice = null
        wholeRoute = null
        showWhenReady = showWhole
        history = PlanHistory(RoutePlan(points, profile, alternative = alternative))
        compute()
        render()
    }

    /**
     * „Routing-Daten laden“: die Kacheln aus [Planner.tilesToLoad] nacheinander laden; nach jeder fertigen Kachel zeigt
     * die Leiste nur noch die übrigen, nach der letzten wird gerechnet. Schlägt ein Download fehl, steht seine Meldung da
     * und der Rest bleibt liegen.
     */
    fun loadTiles(tiles: List<String>) {
        val need = state as? PlanState.NeedTiles ?: return
        routing.clearMessage()
        loadQueue.clear()
        loadQueue += Planner.tilesToLoad(need.copy(tiles = tiles), routing.loaded.keys)
        loadNext(need)
    }

    private fun loadNext(need: PlanState.NeedTiles) {
        val name = loadQueue.removeFirstOrNull() ?: return compute()
        routing.download(name, DownloadOwner.PLANNER) { result ->
            if (result !is TileDownload.Done || !active || state !is PlanState.NeedTiles) {
                loadQueue.clear()
                return@download
            }
            if (loadQueue.isEmpty()) {
                compute()
            } else {
                state = need.copy(tiles = loadQueue.toList())
                loadNext(need)
            }
        }
    }

    /** „Abbrechen“ neben dem Fortschritt. */
    fun cancelLoad() {
        loadQueue.clear()
        routing.cancel()
    }

    /** Routing-Daten anderswo (Einstellungen) geladen: fehlte dem Plan nichts mehr, jetzt rechnen. */
    fun onTilesChanged() {
        val need = state as? PlanState.NeedTiles ?: return
        if (active && routing.progress == null && loadQueue.isEmpty() && !need.broken && need.tiles.all { it in routing.loaded }) compute()
    }

    /**
     * Speichern: bis die Datenbank fertig ist, sind Speichern und Teilen gesperrt (kein Doppel). Hat sich der Plan in der
     * Zwischenzeit geändert, bleibt der Planer mit dem neuen Plan offen.
     */
    fun save(form: SaveForm) {
        val ready = state as? PlanState.Ready ?: return
        if (storing) return
        saving = false
        storing = true
        val savedPlan = plan.copy(selected = null)
        scope.launch {
            val (track, points) = RouteSaving.track(ready, form, defaultName(), System.currentTimeMillis())
            try {
                saveRoute(form.folder, track, points)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // Speicher voll, Datenbank
                Log.w(TAG, "Route nicht gespeichert", e)
                notice = context.getString(R.string.planner_save_failed)
                return@launch
            } finally {
                storing = false
            }
            val text = context.getString(R.string.planner_saved, track.name, PlanFormat.distance(ready.totalM))
            if (plan.copy(selected = null) == savedPlan) {
                onMessage(text)
                close()
            } else {
                notice = text
            }
        }
    }

    /** Planer für eine Navigation weggelegt: Plan und Route bleiben, bis die Navigation endet. */
    var suspended = false
        private set

    /**
     * Eine Navigation startet, mit der geplanten Route oder einem Track: Planer zu, Plan bleibt (Review PR #23: vorher
     * verworfen, ohne Rückfrage) und übersteht auch Drehen und Prozessende (Befund M2). Ein leerer Planer kommt danach
     * nicht wieder.
     */
    fun suspendForNavigation() {
        if (!active) return
        if (plan.points.isEmpty()) return close()
        loadQueue.clear()
        routing.cancelOwn(DownloadOwner.PLANNER)
        if (searchingRoute) cancelSearch()
        forgetWholeRoute()
        active = false
        keepPlan()
        saving = false
        sharing = false
        suspended = true
        render()
    }

    /** Navigation beendet: Planer mit dem Plan von vorher wieder zeigen (nur, wenn er dafür weggelegt wurde). */
    fun resumeAfterNavigation() {
        if (!suspended) return
        suspended = false
        active = true
        if (state !is PlanState.Ready) compute() // nach dem Drehen ist nur der Plan da, nicht die Route
        render()
    }

    /** Activity endet: laufende Berechnung stoppen (sonst rechnet BRouter bis zu 30 s weiter). */
    fun stop() = cancelCompute()

    /** Geplante Route ohne Speichern teilen (GPX/KML/KMZ über den vorhandenen Teilen-Weg). */
    fun share(format: GeoFormat) {
        sharing = false
        val ready = state as? PlanState.Ready
        if (ready == null) {
            if (state is PlanState.Computing) shareWhenReady = format
            return
        }
        val name = defaultName()
        val (track, points) = RouteSaving.track(ready, RouteSaving.form(ready, name, ""), name, System.currentTimeMillis())
        shareFile(ExportTarget.Draft(track, points), format)
    }

    fun defaultName(): String = context.getString(R.string.planner_default_name, LiveFormat.dateTime(System.currentTimeMillis()))

    /** Nach dem Rechnen: Gewähltes teilen. Gibt es die Route nicht mehr, geht die Formatwahl still zu. */
    private fun settleSharing() {
        if (state !is PlanState.Ready) sharing = false
        shareWhenReady?.let(::share)
    }

    private fun update(next: RoutePlan, showWhole: Boolean = false) {
        val changed = next.points != plan.points || next.profile != plan.profile
        notice = null
        wholeRoute = null
        showWhenReady = showWhole
        // Eine Variante gilt nur für die Punkte, für die sie gesucht wurde.
        history = history.change(if (changed) next.copy(alternative = 0) else next)
        if (changed) compute()
        render()
        if (!changed && showWhole) offerWholeRoute()
    }

    private fun compute() {
        cancelCompute()
        shareWhenReady = null
        val current = plan
        val gen = ++generation
        if (!current.canRoute) {
            state = PlanState.Idle
            settleSharing()
            return
        }
        val missing = Planner.missingTiles(current, routing.loaded.keys)
        if (missing.isNotEmpty()) {
            state = PlanState.NeedTiles(missing)
            settleSharing()
            return
        }
        state = PlanState.Computing
        job = scope.launch {
            val result = calculate { it.route(current) }
            if (gen != generation) return@launch
            Planner.stateOf(result, current)?.let {
                state = it
                render()
                if (showWhenReady) offerWholeRoute()
                settleSharing()
            }
        }
    }

    private fun cancelCompute() {
        job?.cancel()
        searchingRoute = false
        calculator.cancel()
    }

    /** Linie nur zum aktuellen Ergebnis; während des Rechnens nur die Punkte. */
    private fun render() {
        if (!active) {
            showPlan(emptyList(), emptyList(), null)
            return
        }
        val ready = state as? PlanState.Ready
        showPlan(ready?.route?.points?.map { GeoPoint(it.lat, it.lon) }.orEmpty(), ready?.offRoad.orEmpty(), plan)
    }

    /** Offener oder weggelegter Planer mit Punkten und Profil übersteht Drehen und Prozessende; gerechnet wird neu, „Rückgängig“ beginnt leer. */
    fun saveState(out: Bundle) {
        if (!active && !suspended) return
        out.putBoolean(KEY_ACTIVE, active)
        out.putBoolean(KEY_SUSPENDED, suspended)
        out.putDoubleArray(KEY_LAT, plan.points.map { it.lat }.toDoubleArray())
        out.putDoubleArray(KEY_LON, plan.points.map { it.lon }.toDoubleArray())
        out.putString(KEY_PROFILE, plan.profile.name)
        out.putInt(KEY_ALTERNATIVE, plan.alternative)
        // Wohin es danach gehen sollte ([afterClose]), lässt sich nicht sichern: Dann fragt der Planer beim nächsten Antippen neu.
        out.putBoolean(KEY_CONFIRM_CLOSE, confirmClose && afterClose == null)
        // Schon gewählt, aber noch nicht geteilt: Dann fragt die Formatwahl nach dem Drehen noch einmal.
        out.putBoolean(KEY_SHARING, sharing || shareWhenReady != null)
        out.putBoolean(KEY_SHOW_WHOLE, showWhenReady || wholeRoute != null)
    }

    fun restoreState(saved: Bundle?) {
        val wasSuspended = saved?.getBoolean(KEY_SUSPENDED) == true
        if (saved == null || !(saved.getBoolean(KEY_ACTIVE) || wasSuspended)) return
        val lat = saved.getDoubleArray(KEY_LAT) ?: DoubleArray(0)
        val lon = saved.getDoubleArray(KEY_LON) ?: DoubleArray(0)
        val profile = RoutingProfile.entries.firstOrNull { it.name == saved.getString(KEY_PROFILE) } ?: RoutingProfile.HIKING
        val alternative = saved.getInt(KEY_ALTERNATIVE)
        val points = lat.indices.filter { it < lon.size }.map { GeoPoint(lat[it], lon[it]) }
        if (wasSuspended) {
            history = PlanHistory(RoutePlan(points, profile, alternative = alternative))
            suspended = true
        } else {
            sharingState.value = saved.getBoolean(KEY_SHARING) // vor dem Rechnen: Ohne Route geht die Formatwahl gleich wieder zu
            load(points, profile, alternative, showWhole = saved.getBoolean(KEY_SHOW_WHOLE))
            confirmClose = saved.getBoolean(KEY_CONFIRM_CLOSE)
        }
    }

    private companion object {
        const val TAG = "LcPlanner"
        const val KEY_ACTIVE = "planner.active"
        const val KEY_SUSPENDED = "planner.suspended"
        const val KEY_LAT = "planner.lat"
        const val KEY_LON = "planner.lon"
        const val KEY_PROFILE = "planner.profile"
        const val KEY_ALTERNATIVE = "planner.alternative"
        const val KEY_CONFIRM_CLOSE = "planner.confirmClose"
        const val KEY_SHARING = "planner.sharing"
        const val KEY_SHOW_WHOLE = "planner.showWhole"
    }
}

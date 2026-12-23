package de.ctreitges.locuscraft.ui

import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.map.MapArea
import de.ctreitges.locuscraft.map.NeedleState
import de.ctreitges.locuscraft.map.RotationMode
import de.ctreitges.locuscraft.recording.ProblemAction
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageBar

/** Was der Kartenbildschirm anzeigt; alles andere (Berechtigung, Karte laden) regelt die Activity. */
data class MapScreenState(
    val hasMap: Boolean,
    val follow: FollowState,
    /** Die eine sichtbare Meldung ([MapMessages]); sie steht in jedem Zustand über der Leiste, auch ohne Karte. */
    val message: TsMessage? = null,
    val recording: RecordingUi = RecordingUi.Idle,
    /** Gezeigt wird die OpenAndroMaps-Karte (Mapsforge): Quellenangabe nennt OpenAndroMaps. */
    val openAndroMaps: Boolean = false,
    /** Quellen, die eine PMTiles-Datei selbst nennt ([de.ctreitges.locuscraft.map.PmtilesSources]). */
    val fileSources: String? = null,
    val needle: NeedleState = NeedleState(RotationMode.NORTH_UP),
)

/** Rückmeldungen des Kartenbildschirms an die Activity; die Einträge des Menüs stehen in [MenuActions]. */
data class MapScreenActions(
    val onFollow: () -> Unit,
    /** „Schließen“ an der Meldung oder abgelaufene Frist, und ihr zweiter Knopf. */
    val onMessageClose: () -> Unit = {},
    val onMessageAction: () -> Unit = {},
    /** Eine Bestätigung ohne Knopf geht von selbst. */
    val onMessageTimeout: () -> Unit = {},
    /** Wo die Meldung liegt ([MessagePlace]); ohne das bleiben ihre Knöpfe gesperrt. */
    val messagePlace: Modifier = Modifier,
    val onRecord: () -> Unit = {},
    val onPauseResume: () -> Unit = {},
    val onStop: () -> Unit = {},
    /** Abhilfe zu einem Problem der Aufzeichnung (Erlauben, Standort einschalten, Speicher ansehen, Fortsetzen). */
    val onRecordingProblem: (ProblemAction) -> Unit = {},
    val onMenu: () -> Unit = {},
    /** Nadel angetippt: öffnet das Blatt „Kartendrehung“ ([RotationSheet]). */
    val onNeedle: () -> Unit = {},
    /** Um so viele Stufen vergrößern (negativ: verkleinern). */
    val onZoom: (Int) -> Unit = {},
    /** Schnellpunkt am Standort (F25). */
    val onQuickPoint: () -> Unit = {},
)

/**
 * Karte bis zum oberen Bildschirmrand, darauf nur Nadel, Plus/Minus und Folgen; darunter die Leiste des laufenden
 * Zustands und immer Aufzeichnen · Menü · Punkt hier (docs/design/map-screen.md). Alle übrigen Funktionen stehen im
 * Menü. Langes Tippen auf die Karte legt einen Punkt an (regelt die Activity). [insets]: Systemleisten und
 * Kamera-Ausschnitt; die Flächen reichen bis zum Bildschirmrand, nur der Inhalt hält Abstand.
 */
@Composable
fun MapScreen(
    mapView: View,
    state: MapScreenState,
    actions: MapScreenActions,
    modifier: Modifier = Modifier,
    insets: PaddingValues = PaddingValues(),
    /** Planen oder Ziel: belegt Arbeitszeile und die drei Plätze; null = nur Karte. */
    work: BarWork? = null,
    navigation: NavigationUi? = null,
    /** Nach „Stopp“ ([FinishedRecordingPanel]); steht über der unteren Leiste und ersetzt sie nicht. */
    finishedPanel: (@Composable () -> Unit)? = null,
    /** Statt der Karte, solange es keine gibt ([FirstRunMap]). */
    emptyMap: @Composable () -> Unit = {},
    mapBearing: () -> Float = { 0f },
    metersPerPixel: () -> Double = { 0.0 },
    /** false = ein anderer Bildschirm liegt darüber: Zurück gehört dann ihm. */
    onTop: Boolean = true,
    /** Ist etwas aufgeklappt, kommt hier, wie man es zuklappt; sonst null. */
    onOpenPanel: (close: (() -> Unit)?) -> Unit = {},
    /** Wo eine ganze Linie auf der Karte frei liegt ([lineArea]); kommt bei jeder Änderung neu. */
    onLineArea: (MapArea) -> Unit = {},
) {
    val recording = state.recording
    val active = recording as? RecordingUi.Active
    val guiding = navigation != null && !navigation.state.view.finished
    // Höchstens ein Bereich ist aufgeklappt. Er hängt bewusst nicht am Bestehen der Aufzeichnung: Nach dem Drehen kommt
    // sie erst nach dem ersten Bild aus der Datenbank, der Zustand wäre dann schon verworfen.
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val running = work != null && (active != null || guiding)
    val open = opened?.takeIf {
        when (it) {
            OPEN_RECORDING -> work == null && active != null
            OPEN_NAVIGATION -> work == null && guiding
            OPEN_RUNNING -> running
            else -> it == work?.id
        }
    }
    LaunchedEffect(guiding) { if (!guiding && opened == OPEN_NAVIGATION) opened = null }
    // „Stopp“ in der Benachrichtigung: „Weiter aufzeichnen“ beginnt danach zugeklappt. Nur wer sie hier schon gesehen hat,
    // schließt: Nach dem Drehen fehlt sie im ersten Bild noch.
    var recorded by remember { mutableStateOf(false) }
    LaunchedEffect(active != null) {
        if (recorded && active == null && (opened == OPEN_RECORDING || opened == OPEN_RUNNING && !guiding)) opened = null
        recorded = active != null
    }
    // Jede Arbeit beginnt zugeklappt. Gemerkt wird die vorige, damit das Drehen den offenen Bereich nicht schließt.
    var lastWork by rememberSaveable { mutableStateOf(work?.id) }
    LaunchedEffect(work?.id) {
        if (lastWork != work?.id) opened = null
        lastWork = work?.id
    }
    fun toggle(part: String) {
        opened = part.takeIf { open != part }
    }
    BackHandler(enabled = onTop && open != null) { opened = null }
    val reportOpen by rememberUpdatedState(onOpenPanel)
    LaunchedEffect(open != null) { reportOpen(if (open != null) ({ opened = null }) else null) }

    val barActions = MapBarActions(
        onRecord = {
            opened = null // Jede neue Aufzeichnung beginnt zugeklappt.
            actions.onRecord()
        },
        onToggleRecording = { toggle(OPEN_RECORDING) },
        onMenu = {
            if (work != null) opened = null
            actions.onMenu()
        },
        onPointHere = {
            if (work != null) opened = null
            actions.onQuickPoint()
        },
    )
    val workLine: @Composable (BarWork) -> Unit = {
        PanelLine(open == it.id, if (it.lineToggles) ({ toggle(it.id) }) else null, Modifier.testTag(WORK_LINE_TAG), it.line)
    }
    val direction = LocalLayoutDirection.current
    val statusBar = insets.calculateTopPadding()
    // Die Abbiege-Karte hält schon Abstand zur Statusleiste, die Karte beginnt dann erst darunter.
    val top = if (navigation == null) statusBar else 0.dp
    MapScreenLayout(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = insets.calculateStartPadding(direction), end = insets.calculateEndPadding(direction)),
        coveredTop = top,
        statusBar = statusBar,
        // Über Quellenangabe und Maßstab; ist etwas aufgeklappt, zählt der Platz mehr.
        messageGap = if (open == null) ABOVE_SOURCES + sourcesLift(state) else MESSAGE_GAP_OPEN,
        open = open,
        turnCard = { navigation?.let { TurnCard(it.state, it.onClose, top = statusBar) } },
        map = {
            // clipToBounds: Die Kartenansicht zeichnet sonst über ihre Fläche hinaus, auch unter die Leiste.
            Box(Modifier.fillMaxSize().clipToBounds().testTag(MAP_AREA_TAG)) {
                if (state.hasMap) {
                    AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
                    if (navigation == null) StatusBarShade(top)
                    // Auf der Kartenfläche, nicht bei den Bedienelementen: Die rücken bei Aufgeklapptem hoch, die Kartenmitte nicht.
                    if (work?.crosshair == true) MapCrosshair(Modifier.align(Alignment.Center))
                } else {
                    EmptyMap(top, emptyMap)
                }
            }
        },
        // Der Hinweis fehlt, solange etwas aufgeklappt ist: Dann klappt Tippen auf die Karte nur zu.
        controls = { if (state.hasMap) MapOverlay(state, actions, top, mapBearing, metersPerPixel, work?.tapHint.takeIf { open == null }, work?.crosshair == true, onLineArea) },
        // Solange etwas aufgeklappt ist, macht die gespeicherte Aufzeichnung Platz; sie ist danach wieder da.
        finished = finishedPanel.takeIf { open == null && active == null },
        lines = {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
                if (active?.problem != null && open != OPEN_RECORDING && open != OPEN_RUNNING) {
                    // Zugeklappt fehlt der Knopf „Fortsetzen“, darum steht er hier (paused = false).
                    RecordingProblemRow(
                        active.problem, paused = false, actions.onRecordingProblem,
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                if (work != null) {
                    if (running) RunningLine(active, navigation?.state.takeIf { guiding }, open == OPEN_RUNNING) { toggle(OPEN_RUNNING) }
                    if (open != OPEN_RUNNING) workLine(work)
                } else if (navigation != null && guiding) {
                    PanelLine(open == OPEN_NAVIGATION, { toggle(OPEN_NAVIGATION) }, Modifier.testTag(REST_LINE_TAG)) {
                        RestText(navigation.state, withTime = true)
                    }
                }
            }
        },
        details = {
            val recordingPart: @Composable (Boolean) -> Unit = { scrolls ->
                if (active != null) {
                    RecordingPanel(
                        active,
                        actions.onPauseResume,
                        onStop = {
                            opened = null
                            actions.onStop()
                        },
                        actions.onRecordingProblem,
                        scrolls = scrolls,
                    )
                }
            }
            when (open) {
                null -> Unit
                OPEN_RECORDING -> recordingPart(true)
                OPEN_NAVIGATION -> navigation?.let { NavigationDetails(it) }
                OPEN_RUNNING -> when {
                    navigation == null || !guiding -> recordingPart(true)
                    active == null -> NavigationDetails(navigation)
                    else -> {
                        // Beides zusammen kann höher als der Platz werden, dann rollt alles gemeinsam.
                        Column(Modifier.fillMaxWidth().panelScroll()) {
                            recordingPart(false)
                            HorizontalDivider()
                            NavigationDetails(navigation, scrolls = false)
                        }
                    }
                }
                else -> work?.let { WorkDetails(it, recordingIdle = active == null, barActions) { opened = null } }
            }
        },
        // Die Laufzeile klappt direkt unter sich auf, die Arbeitszeile steht dann darunter.
        below = { if (work != null && open == OPEN_RUNNING) workLine(work) },
        bar = {
            MapBar(
                recording = recording,
                recordingOpen = open == OPEN_RECORDING,
                actions = barActions,
                modifier = Modifier.padding(bottom = insets.calculateBottomPadding()),
                work = work,
                workOpen = work != null && open == work.id,
                onWork = { place ->
                    if (place.togglesDetails && work != null) {
                        toggle(work.id)
                    } else {
                        opened = null
                        place.onClick()
                    }
                },
            )
        },
        message = { state.message?.let { MapMessage(it, actions) } },
    )
}

/** Lange Meldungen rollen bei wenig Platz, aber nur ihr Text: „Schließen“ und der zweite Knopf sind immer ganz zu sehen. */
@Composable
private fun MapMessage(message: TsMessage, actions: MapScreenActions) {
    val scroll = key(message) { rememberScrollState() }
    Surface(shape = MaterialTheme.shapes.medium, shadowElevation = 6.dp, modifier = actions.messagePlace.testTag(MAP_MESSAGE_TAG)) {
        TsMessageBar(
            message, actions.onMessageClose,
            onAction = actions.onMessageAction, onTimeout = actions.onMessageTimeout, textScroll = Modifier.scrollbar(scroll).verticalScroll(scroll),
        )
    }
}

/**
 * Aufgeklappte Arbeitszeile: Der Inhalt rollt bei wenig Platz, die Fußreihe mit Menü und „Punkt hier“ bleibt stehen.
 */
@Composable
private fun WorkDetails(work: BarWork, recordingIdle: Boolean, actions: MapBarActions, close: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.weight(1f, fill = false).panelScroll()) {
            DetailsColumn { work.details(close) }
        }
        FootRow(recordingIdle, actions)
    }
}

/**
 * Von oben nach unten: Abbiege-Karte, Karte, gespeicherte Aufzeichnung, Zeilen, Aufgeklapptes, Zeile darunter, Leiste.
 * Aufgeklapptes ([details]) legt sich über die Karte und schiebt nur Zeilen und Bedienelemente hoch; die Karte behält
 * ihre Größe, der Standort springt nicht. [finished] und Aufgeklapptes lassen mindestens [MIN_MAP] Karte frei; ist dafür zu wenig Platz,
 * bekommen sie [MIN_PANEL] bzw. 40 % der Höhe. Für seine Knöpfe darf [finished] höher werden, bis nur noch [LOW_MAP] Karte frei ist, und
 * noch höher, wenn sonst ein Knopf nicht ganz in seinen rollenden Teil passte ([FinishedHeights]). Reicht es auch ganz ohne Karte nicht, rollt
 * das ganze Feld; niedriger als ein Knopf wird es nie, notfalls liegt die Meldung auf der Abbiege-Karte.
 * Zeilen und Leiste sind immer ganz da. Lassen sie dem Feld weniger als einen Knopf oder dem Aufgeklappten neben einer Zeile Meldung weniger
 * als seine stehenden Knöpfe und einen ganzen Knopf im rollenden Teil, rollt die ganze Leiste ([PanelSizes.tooLow]). Zugeklappt rollt sie,
 * sobald sie der Meldung auch auf der Abbiege-Karte weniger als eine Zeile und ihre Knöpfe ließe.
 * Ist der Bildschirm niedrig (Handy quer), rollt immer die ganze Leiste, damit kein Knopf abgeschnitten wird. Eine Meldung
 * zeigt dort immer eine Zeile und ihre Knöpfe: Die Leiste macht Platz bis auf [LOW_PANEL_BESIDE_MESSAGE], reicht das
 * nicht, liegt die Meldung auf der Abbiege-Karte.
 * Die Meldung ([message]) liegt [messageGap] über der Leiste auf der Karte. Auch über ihr bleiben [MIN_MAP] Karte frei,
 * solange sie dafür nicht unter [MIN_MESSAGE] schrumpfen müsste; Aufgeklapptes macht ihr Platz. Eine Zeile Text und alle Knöpfe der
 * Meldung stehen immer ganz im Bild, auch wenn sie bei großer Schrift untereinander stehen: Notfalls liegt die Meldung auf der
 * Abbiege-Karte, und reicht auch das nicht, rollt die ganze Leiste.
 */
@Composable
private fun MapScreenLayout(
    modifier: Modifier,
    /** So viel der Karte verdeckt oben die Statusleiste; zählt nicht als freie Karte. */
    coveredTop: Dp,
    /** Höhe der Statusleiste, auch wenn die Abbiege-Karte darunter liegt. */
    statusBar: Dp,
    messageGap: Dp,
    /** Der aufgeklappte Bereich; null = nichts ist aufgeklappt, [details] ist dann leer. */
    open: String?,
    turnCard: @Composable () -> Unit,
    map: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    finished: (@Composable () -> Unit)?,
    lines: @Composable () -> Unit,
    details: @Composable () -> Unit,
    below: @Composable () -> Unit,
    bar: @Composable () -> Unit,
    message: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier) {
        val largeFont = (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f)
        val low = maxHeight < LOW_SCREEN + LOW_SCREEN_LARGE_FONT * largeFont
        val lowScroll = rememberScrollState()
        // Hochkant hat jedes Feld nach „Stopp“ und jeder aufgeklappte Bereich seine eigene Rollstelle: Ein neuer beginnt oben.
        val areaScroll = key(finished == null, open) { rememberScrollState() }
        val scroll = if (low) lowScroll else areaScroll
        val sizes = remember { PanelSizes() }
        val rolls = low || sizes.tooLow
        // Rollt die ganze Leiste, übernimmt sie die Rollstelle des Bereichs; der rollt dann nicht selbst.
        val openPart = @Composable { CompositionLocalProvider(LocalPanelScroll provides PanelScroll(areaScroll.takeUnless { rolls }), content = details) }
        // Eine Fläche für alles: So hoch wie die Leiste, auch wenn die Karte dahinter erst im nächsten Bild Platz macht.
        val ground = Modifier.background(MaterialTheme.colorScheme.surfaceContainer)
        val panel = @Composable {
            // Gleicher Aufbau in beiden Fällen: Beim Drehen und Umschalten bleiben offene Rückfragen und Eingaben stehen, die Rollstelle auch.
            PanelLayout(if (rolls) ground.scrollbar(scroll).verticalScroll(scroll) else ground, sizes, areaScroll, coveredTop, finished, lines, openPart, below, bar)
        }
        Layout(contents = listOf(turnCard, map, controls, panel, message), modifier = Modifier.fillMaxSize()) { parts, constraints ->
            val (width, height) = constraints.maxWidth to constraints.maxHeight
            fun measure(part: Int, maxHeight: Int) =
                parts[part].map { it.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = maxHeight.coerceAtLeast(0))) }

            val cardPart = measure(0, height)
            val space = maxOf(height - cardPart.height(), 0)
            sizes.screen = height
            val messageWidth = maxOf(width - (MAP_EDGE + BESIDE_FOLLOW).roundToPx(), 0)
            val wideGap = messageGap.roundToPx()
            val messageWants = parts[4].maxOfOrNull { it.maxIntrinsicHeight(messageWidth) } ?: 0
            // Eine Zeile Text und alle Knöpfe, so hoch sie mit dieser Schrift und Breite sind.
            val messageNeeds = parts[4].maxOfOrNull { it.minIntrinsicHeight(messageWidth) } ?: 0
            val messageMin = maxOf(MIN_MESSAGE.roundToPx(), messageNeeds)
            val reserved = if (messageWants == 0) 0 else minOf(messageWants, messageMin) + wideGap
            // So viel bekommt die Meldung auf jeden Fall.
            val messageLeast = if (low) minOf(messageWants, maxOf((LOW_MESSAGE + LOW_MESSAGE_LARGE_FONT * largeFont).roundToPx(), messageNeeds)) else messageNeeds
            // Die Knöpfe nach „Stopp“ gehen der Karte vor, eine Meldung behält dabei nur eine Zeile und ihre Knöpfe.
            val withoutMap = space - if (messageWants == 0) 0 else messageLeast + MESSAGE_GAP_OPEN.roundToPx()
            sizes.withoutMap = withoutMap
            val besideMessage = maxOf(withoutMap - coveredTop.roundToPx(), LOW_PANEL.roundToPx()).coerceAtMost(space)
            // Zugeklappt weicht die Leiste erst, wenn die Meldung auch auf der Abbiege-Karte keinen Platz mehr hat: Sie bleibt unter der Statusleiste.
            val most = if (open == null) minOf(space, withoutMap + cardPart.height() - statusBar.roundToPx()) else besideMessage
            val rollingMost = if (open == null && finished == null) most else besideMessage
            sizes.rollingMost = rollingMost
            // Nur gemessene Höhen, die in beiden Fällen gleich sind: Das Umschalten ändert die Antwort nicht.
            fun tooLow() = most - sizes.beside < sizes.areaLeast
            val limit = when {
                !rolls -> maxOf(space - reserved, 0)
                // Rollt die Leiste gleich nicht mehr, behält sie in diesem letzten Bild ihre Höhe, sonst ginge die Rollstelle verloren.
                !low -> if (tooLow()) rollingRoom(rollingMost, sizes.finishedLeast) else sizes.room.coerceAtMost(space)
                messageWants == 0 -> maxOf(space - LOW_MAP.roundToPx(), LOW_PANEL.roundToPx()).coerceAtMost(space)
                else -> {
                    val forMessage = coveredTop.roundToPx() + messageLeast + MESSAGE_GAP_OPEN.roundToPx()
                    maxOf(space - maxOf(LOW_MAP.roundToPx(), forMessage), LOW_PANEL_BESIDE_MESSAGE.roundToPx()).coerceAtMost(space)
                }
            }
            sizes.room = limit
            // Aufgeklapptes hängt auch an [PanelSizes.room]. Daraus erführe die Leiste eine neue Grenze erst nach dem Bild und spränge, wenn eine
            // Meldung kommt. Darum steckt die Grenze auch in der größten Breite: Andere Vorgaben messen sofort neu, breiter wird die Leiste nicht.
            val panelPart = if (rolls || open == null) {
                measure(3, if (rolls) limit else most)
            } else {
                parts[3].map { it.measure(Constraints(minWidth = width, maxWidth = width + limit, maxHeight = most)) }
            }
            val panelHeight = panelPart.height()
            sizes.tooLow = tooLow()
            // Wird es eng, verdeckt die Meldung Quellenangabe und Maßstab, solange sie steht.
            val tight = (rolls || panelHeight > limit) && space - panelHeight - coveredTop.roundToPx() - wideGap < messageLeast
            val gap = if (tight) minOf(wideGap, MESSAGE_GAP_OPEN.roundToPx()) else wideGap
            val mapHeight = space - minOf(sizes.besideMap, panelHeight)
            val mapPart = parts[1].map { it.measure(Constraints.fixed(width, maxOf(mapHeight, 0))) }
            val controlsPart = parts[2].map { it.measure(Constraints.fixed(width, space - panelHeight)) }
            val aboveGap = maxOf(space - panelHeight - gap - coveredTop.roundToPx(), 0)
            val messageLimit = maxOf(aboveGap - MIN_MAP.roundToPx(), messageMin).coerceAtMost(aboveGap)
                .coerceAtLeast(minOf(messageLeast, maxOf(height - panelHeight - gap, 0)))
            val messagePart = parts[4].map { it.measure(Constraints(minWidth = messageWidth, maxWidth = messageWidth, maxHeight = messageLimit)) }
            layout(width, height) {
                mapPart.forEach { it.place(0, cardPart.height()) }
                controlsPart.forEach { it.place(0, cardPart.height()) }
                cardPart.forEach { it.place(0, 0) }
                messagePart.forEach { it.placeRelative(MAP_EDGE.roundToPx(), height - panelHeight - gap - it.height) }
                panelPart.forEach { it.place(0, height - panelHeight) }
            }
        }
    }
}

/** Maße, die [PanelLayout] und [MapScreenLayout] beim Messen austauschen (in Pixeln). */
private class PanelSizes(var screen: Int = 0, var details: Int = 0) {
    /** Höhe für die Leiste; rollt sie, ihre sichtbare Höhe. Ein Zustand, damit die Leiste nach einer Änderung neu misst. */
    var room by mutableIntStateOf(0)

    /** Höhe für die Leiste, wenn die Knöpfe nach „Stopp“ hochkant auch den Platz der Karte brauchen. */
    var withoutMap by mutableIntStateOf(0)

    /** So hoch darf die Leiste höchstens zu sehen sein, wenn sie hochkant wegen [tooLow] rollt. */
    var rollingMost by mutableIntStateOf(0)

    /** [FinishedHeights.least] als Zustand: Ändert es sich, bekommt die rollende Leiste eine neue Höhe. Ohne Feld endlos: Dann bleibt keine Karte frei. */
    var finishedLeast by mutableIntStateOf(0)

    val finished = FinishedHeights()

    /** So viel brauchen Zeilen und Leiste neben dem Feld nach „Stopp“ oder dem Aufgeklappten. Ein Zustand: Endet der Planer, rollt die Leiste nicht weiter. */
    var beside by mutableIntStateOf(0)

    /** Alles außer dem Aufgeklappten: So hoch endet die Karte. Ein Zustand: Beim Pausieren wächst nur die Leiste, die Karte muss trotzdem folgen. */
    var besideMap by mutableIntStateOf(0)

    /** Der höchste Knopf des Felds nach „Stopp“ oder die stehenden Knöpfe des Aufgeklappten und ein ganzer in seinem rollenden Teil. */
    var areaLeast by mutableIntStateOf(0)

    /** Neben Zeilen, Leiste und dem kleinsten Platz der Meldung bleibt weniger als [areaLeast], zugeklappt gar nichts: Dann rollt die ganze Leiste. */
    var tooLow by mutableStateOf(false)
}

/** Sichtbare Höhe der hochkant rollenden Leiste: [LOW_MAP] Karte bleibt frei, außer die Knöpfe nach „Stopp“ brauchen den Platz. */
private fun Density.rollingRoom(most: Int, least: Int) = if (least <= most) maxOf(most - LOW_MAP.roundToPx(), least) else most

/** Gespeicherte Aufzeichnung, Zeilen, Aufgeklapptes, Zeile darunter und Leiste untereinander; in einem rollenden Bereich so hoch, wie der Inhalt es braucht. */
@Composable
private fun PanelLayout(
    modifier: Modifier,
    sizes: PanelSizes,
    areaScroll: ScrollState,
    coveredTop: Dp,
    finished: (@Composable () -> Unit)?,
    lines: @Composable () -> Unit,
    details: @Composable () -> Unit,
    below: @Composable () -> Unit,
    bar: @Composable () -> Unit,
) {
    val heights = sizes.finished
    // Das Feld rollt selbst.
    val finishedPart = @Composable { if (finished != null) CompositionLocalProvider(LocalFinishedHeights provides heights, content = finished) }
    Layout(contents = listOf(finishedPart, lines, details, below, bar), modifier = modifier) { parts, constraints ->
        val width = constraints.minWidth
        fun measure(part: Int, maxHeight: Int) =
            parts[part].map { it.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = maxHeight.coerceAtLeast(0))) }

        // Teile, die selbst rollen, brauchen eine endliche Höhe.
        val endless = ROLLING_CONTENT.roundToPx()
        // Zeilen und Leiste zeigen immer ihre ganze Höhe, auch wenn eine Meldung Platz braucht.
        val (linesPart, belowPart, barPart) = listOf(1, 3, 4).map { measure(it, endless) }
        val others = barPart.height() + belowPart.height() + linesPart.height()
        sizes.beside = others
        val finishedNeeds = parts[0].maxOfOrNull { it.minIntrinsicHeight(width) } ?: 0
        sizes.finishedLeast = if (finished == null) Int.MAX_VALUE else heights.least
        val areaLeast = if (finished == null) parts[2].maxOfOrNull { it.minIntrinsicHeight(width) } ?: 0 else heights.button
        sizes.areaLeast = areaLeast
        // Rollen kann die Leiste erst im nächsten Bild; so hoch wie dann ist alles schon jetzt, sonst spränge das Feld.
        val rollsNext = constraints.hasBoundedHeight && constraints.maxHeight - others < areaLeast
        val rolls = !constraints.hasBoundedHeight || rollsNext
        val room = if (rollsNext) rollingRoom(sizes.rollingMost, sizes.finishedLeast) else sizes.room
        val free = maxOf((if (rolls) endless else room) - others, 0)
        val least = minOf(MIN_PANEL.roundToPx(), sizes.screen * 2 / 5)
        val top = coveredTop.roundToPx()
        val limit = if (rolls) free else maxOf(free - top - MIN_MAP.roundToPx(), least).coerceAtMost(free)
        // Rollt die Leiste, rutschen Zeilen und Leiste erst nach unten, wenn die Knöpfe den Platz brauchen.
        val finishedMost = if (rolls) room else free - top - LOW_MAP.roundToPx()
        val withoutMap = if (rolls) room else sizes.withoutMap - others - top
        val finishedRoom = if (rolls) room - others else limit
        val finishedHeight = when {
            finishedNeeds <= finishedMost -> minOf(maxOf(finishedRoom, finishedNeeds), finishedMost)
            // Die übrigen Knöpfe rollen mit, der höchste passt ganz hinein. Niedrig ist es die ganze sichtbare Leiste.
            heights.least <= withoutMap -> maxOf(minOf(limit, finishedMost), heights.least)
            // Alles rollt: mit der Leiste, sonst im Feld.
            rolls -> free
            else -> maxOf(minOf(least, withoutMap), heights.button)
        }
        val finishedPlaced = measure(0, finishedHeight)
        val detailsHeight = when {
            // Ist der Bereich gerollt, bleibt er in diesem Bild so hoch: Fände alles Platz, ginge seine Rollstelle verloren, bevor die Leiste sie übernimmt.
            rollsNext && areaScroll.value > 0 -> sizes.details
            rolls -> free
            else -> maxOf(limit, areaLeast).coerceAtMost(constraints.maxHeight - others)
        }
        val detailsPart = measure(2, detailsHeight)
        val order = listOf(finishedPlaced, linesPart, detailsPart, belowPart, barPart)
        sizes.details = detailsPart.height()
        val content = order.sumOf { it.height() }
        sizes.besideMap = content - sizes.details
        layout(width, if (rollsNext) minOf(room, content) else content) {
            var y = 0
            order.forEach { part ->
                part.forEach { it.place(0, y) }
                y += part.height()
            }
        }
    }
}

private fun List<Placeable>.height() = maxOfOrNull { it.height } ?: 0

/** Bedienelemente auf der Karte: oben die Nadel, unten rechts Plus/Minus und Folgen, unten links Maßstab und Quellenangabe. */
@Composable
private fun MapOverlay(
    state: MapScreenState,
    actions: MapScreenActions,
    top: Dp,
    mapBearing: () -> Float,
    metersPerPixel: () -> Double,
    tapHint: String?,
    crosshair: Boolean,
    onLineArea: (MapArea) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val free = maxHeight - top
        val whole = DpSize(maxWidth, maxHeight)
        var topRow by remember { mutableIntStateOf(0) }
        val area = with(LocalDensity.current) { lineArea(maxWidth, maxHeight, top, topRow.toDp(), ABOVE_SOURCES + sourcesLift(state)) }
        SideEffect { onLineArea(area) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.align(Alignment.TopStart).padding(start = MAP_EDGE, top = top + NEEDLE_TOP, end = MAP_EDGE).onSizeChanged { topRow = it.height },
        ) {
            CompassNeedle(state.needle, mapBearing, actions.onNeedle)
            tapHint?.let { TapHint(it, if (crosshair) Modifier.clearOfCrosshair(whole, top + NEEDLE_TOP, MAP_EDGE) else Modifier) }
        }
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = MAP_EDGE, bottom = FOLLOW_BOTTOM),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Zoomen geht auch mit zwei Fingern: Ist wenig Karte frei, haben Nadel und Folgen Vorrang.
            if (free >= ZOOM_NEEDS) ZoomButtons(actions.onZoom)
            FollowButton(state.follow, actions.onFollow)
        }
        val lift = sourcesLift(state)
        MapSources(
            stringResource(if (state.openAndroMaps) R.string.map_attribution_oam else R.string.map_attribution),
            Modifier.align(Alignment.BottomStart).padding(start = MAP_EDGE, end = BESIDE_FOLLOW, bottom = lift),
            state.fileSources,
        )
        MapScaleBar(metersPerPixel, Modifier.align(Alignment.BottomStart).padding(start = MAP_EDGE, bottom = ABOVE_SOURCE_TEXT + lift))
    }
}

/** Links unten zeichnet MapLibre sein Logo, das frei bleiben muss; Mapsforge zeichnet dort nichts. */
private fun sourcesLift(state: MapScreenState): Dp = if (state.hasMap && !state.openAndroMaps) MAPLIBRE_LOGO else 0.dp

/** Was das nächste Tippen auf die Karte bewirkt; wird vorgelesen, sobald es sich ändert. */
@Composable
private fun TapHint(text: String, modifier: Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large, shadowElevation = 3.dp) {
        Box(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

@Composable
private fun EmptyMap(top: Dp, content: @Composable () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize().padding(top = top).verticalScroll(rememberScrollState()),
    ) {
        content()
    }
}

private val MAP_EDGE = 12.dp

/** Rechts neben Meldung und Quellenangabe: Folgen (56) mit seinen Abständen. */
private val BESIDE_FOLLOW = 80.dp
private val FOLLOW_BOTTOM = 30.dp

/** Der Maßstab steht über der Schrift der Quellenangabe (5 + 20 hoch) und ist 25 hoch, die Meldung beginnt darüber. */
private val ABOVE_SOURCE_TEXT = 30.dp
private val ABOVE_SOURCES = 56.dp
private val MESSAGE_GAP_OPEN = 8.dp
private val MAPLIBRE_LOGO = 24.dp

/** So viel bekommt eine lange Meldung immer; darüber hinaus wächst sie nur, solange [MIN_MAP] Karte frei bleiben. */
private val MIN_MESSAGE = 160.dp

private val MIN_MAP = 240.dp

/** Zwei große Knöpfe untereinander (Schrift 200 %) und etwas Inhalt darüber. */
private val MIN_PANEL = 256.dp

/**
 * Darunter gilt der Bildschirm als niedrig (Handy quer, geteilter Bildschirm); bei Schrift 200 % kommt der Zuschlag dazu.
 * Bei 560 passten Meldung und „Navigation beenden“ beim Planen noch nicht ganz zusammen, ein Pixel 9 quer hat mit der
 * kleinsten Anzeigegröße 484.
 */
private val LOW_SCREEN = 600.dp
private val LOW_SCREEN_LARGE_FONT = 40.dp

/** So viel Karte bleibt auf einem niedrigen Bildschirm frei, solange die Leiste [LOW_PANEL] hat. */
private val LOW_MAP = 96.dp
private val LOW_PANEL = 144.dp

/** Eine Zeile Meldung und ihre Knöpfe; bei Schrift 200 % kommt der Zuschlag dazu. */
private val LOW_MESSAGE = 104.dp
private val LOW_MESSAGE_LARGE_FONT = 24.dp

/** So viel behält die Leiste neben einer Meldung immer: „Stopp“ (64) mit Rand. */
private val LOW_PANEL_BESIDE_MESSAGE = 96.dp

/** Mehr als jeder Inhalt der Leiste braucht. */
private val ROLLING_CONTENT = 4000.dp

/** Nadel, Plus/Minus und Folgen übereinander samt Abständen. */
private val ZOOM_NEEDS = 218.dp

internal const val MAP_AREA_TAG = "map_area"
internal const val MAP_MESSAGE_TAG = "map_message"

internal const val REST_LINE_TAG = "rest_line"
internal const val WORK_LINE_TAG = "work_line"
private const val OPEN_RECORDING = "recording"
private const val OPEN_RUNNING = "running"
private const val OPEN_NAVIGATION = "navigation"

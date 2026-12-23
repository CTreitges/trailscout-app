package de.ctreitges.locuscraft

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import de.ctreitges.locuscraft.compass.CompassTarget
import de.ctreitges.locuscraft.compass.TargetKind
import de.ctreitges.locuscraft.diagnostics.CrashLog
import de.ctreitges.locuscraft.diagnostics.CrashNoticeDialog
import de.ctreitges.locuscraft.diagnostics.CrashReportDialog
import de.ctreitges.locuscraft.guide.NavigationHub
import de.ctreitges.locuscraft.guide.NavigationService
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationBanner
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.map.MapKind
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.map.PmtilesSources
import de.ctreitges.locuscraft.navigation.GuidanceTarget
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.recording.ProblemAction
import de.ctreitges.locuscraft.recording.RecordingHub
import de.ctreitges.locuscraft.recording.RecordingRules
import de.ctreitges.locuscraft.recording.RecordingService
import de.ctreitges.locuscraft.ui.BackState
import de.ctreitges.locuscraft.ui.BackTarget
import de.ctreitges.locuscraft.ui.FinishedRecordingActions
import de.ctreitges.locuscraft.ui.FirstRunDialog
import de.ctreitges.locuscraft.ui.FirstRunMap
import de.ctreitges.locuscraft.ui.FirstRunPurpose
import de.ctreitges.locuscraft.ui.FinishedRecordingPanel
import de.ctreitges.locuscraft.ui.FollowState
import de.ctreitges.locuscraft.ui.FollowTap
import de.ctreitges.locuscraft.ui.MapMessages
import de.ctreitges.locuscraft.ui.MapScreen
import de.ctreitges.locuscraft.ui.MapScreenActions
import de.ctreitges.locuscraft.ui.MapScreenState
import de.ctreitges.locuscraft.ui.NavigationReplaceDialog
import de.ctreitges.locuscraft.ui.NavigationUi
import de.ctreitges.locuscraft.ui.NoticeAction
import de.ctreitges.locuscraft.ui.NoticeConditions
import de.ctreitges.locuscraft.ui.NoticeEffects
import de.ctreitges.locuscraft.ui.PlannerDialogs
import de.ctreitges.locuscraft.ui.ProfileDialog
import de.ctreitges.locuscraft.ui.pointHere
import de.ctreitges.locuscraft.ui.RecordingUi
import de.ctreitges.locuscraft.ui.RouteFromHereDialog
import de.ctreitges.locuscraft.ui.components.LocalHelp
import de.ctreitges.locuscraft.ui.messagePlace
import de.ctreitges.locuscraft.ui.rememberMessagePlace
import de.ctreitges.locuscraft.ui.Screen
import de.ctreitges.locuscraft.ui.MessageTouch
import de.ctreitges.locuscraft.ui.WorkSwitchDialog
import de.ctreitges.locuscraft.ui.actions
import de.ctreitges.locuscraft.ui.backTarget
import de.ctreitges.locuscraft.ui.followState
import de.ctreitges.locuscraft.ui.followTap
import de.ctreitges.locuscraft.ui.library.LibraryDialogs
import de.ctreitges.locuscraft.ui.library.PreparingDialog
import de.ctreitges.locuscraft.ui.mapPointWork
import de.ctreitges.locuscraft.ui.recordingUi
import de.ctreitges.locuscraft.ui.SettleStartHint
import de.ctreitges.locuscraft.ui.ShowWholeRoute
import de.ctreitges.locuscraft.ui.settleHeldTarget
import de.ctreitges.locuscraft.ui.targetWork
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Inhalt des Kartenbildschirms: Karte mit Leisten, Zurück-Gesten, laufende Effekte und Dialoge. Die deckenden
 * Bildschirme darüber stehen in [MainOverlays], die Meldungen in [MapMessages].
 */
@Composable
internal fun MainActivity.MainScreen(padding: PaddingValues) =
    CompositionLocalProvider(LocalHelp provides help) { MainContent(padding) }

@Composable
private fun MainActivity.MainContent(padding: PaddingValues) {
    val activity = this
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        activity.refreshAccess()
        // Abgelehnt oder Dialog geschlossen: Hinweis mit Weg zu den Einstellungen. „Folgen“ fragt trotzdem wieder das
        // System — zeigt Android keinen Dialog mehr, bleibt es beim Hinweis.
        if (location.access == LocationAccess.NONE) {
            location.onDenied()
        } else if (!mapPoint.active) {
            location.follow()
            // Ohne Karte folgt nichts, dann wäre die Meldung falsch.
            if (camera.shown != null) messages.sayFollow(followTap(allowed = true, FollowState.OFF, location.fix))
        }
        // Eine wegen fehlender Erlaubnis stehende Aufzeichnung läuft damit von selbst weiter.
        if (location.access == LocationAccess.PRECISE) resumeRecordingService()
    }
    // Alter der letzten Position laufend prüfen: steuert „Suche GPS-Signal …“ und das wartende erste Folgen.
    LaunchedEffect(location.access) { location.watchFix() }
    val requestLocation = { askLocation.launch(LocationController.LOCATION_PERMISSIONS) }
    // Aufzeichnung: Die Datenbank ist die einzige Quelle; Dienst schreibt, Bildschirm liest mit.
    val active by remember { dao.observeActiveTrack() }.collectAsState(initial = null)
    val track = active
    val points by remember(track?.id) {
        track?.let { dao.observePoints(it.id) } ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(track?.state) {
        while (track?.state == TrackState.RECORDING) {
            now = System.currentTimeMillis()
            delay(MainActivity.LIVE_TICK_MS)
        }
    }
    LaunchedEffect(points) {
        mapEngine.layers.showRecording(points)
    }
    val recordingStatus by RecordingHub.status.collectAsState()
    // „Erlauben“ im Aufzeichnungsfeld: danach läuft eine unterbrochene Aufzeichnung von selbst weiter.
    val askResume = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        activity.refreshAccess()
        when {
            location.access == LocationAccess.PRECISE ->
                if (finished.shown != null) finished.continueRecording() else resumeRecordingService()
            // Android fragt nicht mehr nach: Nur die Einstellungen helfen noch.
            !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) -> location.openAppSettings()
            location.access == LocationAccess.NONE -> location.onDenied()
        }
    }
    // Navigation: der Dienst schreibt den Stand, die Karte zeigt die geführte Linie.
    val navigation by NavigationHub.state.collectAsState()
    val guidedLine = navigation?.view?.line
    LaunchedEffect(guidedLine) {
        mapEngine.layers.showGuidedLine(guidedLine)
    }
    // Navigation zu Ende (Beenden bzw. Ziel quittiert): den dafür weggelegten Plan wieder zeigen.
    // Wird gerade gemessen oder eine Rundtour gewählt, erst danach: nie zwei zugleich.
    val otherWork = measure.active || round.active
    LaunchedEffect(navigation == null, otherWork) { if (navigation == null && !otherWork) planner.resumeAfterNavigation() }
    val trackEdit = library.trackEdit
    // Fehlten Routing-Daten für den Plan, nach dem Laden neu rechnen.
    LaunchedEffect(routing.loaded, routing.progress) {
        planner.onTilesChanged()
        round.onTilesChanged()
    }
    // Muss vor MapScreen stehen: Aufgeklapptes und Formulare melden sich später an und gehen damit vor.
    val back = backTarget(
        BackState(
            compass = compass.isOpen,
            parking = parking.isOpen,
            coordinateEntry = coords.entering,
            sharing = coords.sharing,
            nearby = nearby.isOpen,
            search = search.open,
            mapPoint = mapPoint.active,
            target = coords.target != null,
            pointForm = library.pointForm != null,
            trackForm = trackEdit != null,
            trackImage = library.trackImage != null,
            screen = library.screen != Screen.MAP,
            otherWork = works.otherShown,
            planner = planner.active,
            plannerForm = planner.saving,
            plannerFormShown = planner.showsSaveScreen,
            plannerPoint = planner.plan.selected != null,
        ),
    )
    BackHandler(enabled = back != null) {
        when (back) {
            BackTarget.COMPASS -> compass.close()
            BackTarget.PARKING -> parking.close()
            BackTarget.COORDINATE_ENTRY -> coords.closeEntry()
            BackTarget.SHARING -> coords.closeShare()
            BackTarget.NEARBY -> nearby.back()
            BackTarget.SEARCH -> search.close()
            BackTarget.MAP_POINT -> mapPoint.cancel()
            BackTarget.TARGET -> coords.clearTarget()
            BackTarget.TRACK_IMAGE -> library.closeImage()
            BackTarget.TRACK_FORM -> library.trackEdit = null
            BackTarget.SCREEN -> library.screen = Screen.MAP
            BackTarget.OTHER_WORK -> works.backFromOther()
            BackTarget.PLANNER_FORM -> planner.saving = false
            BackTarget.PLANNER_POINT -> planner.deselect()
            BackTarget.PLANNER -> planner.requestClose()
            null -> Unit
        }
    }
    LaunchedEffect(coords.marked) { mapEngine.layers.showTarget(coords.marked) }
    LaunchedEffect(coords.held, planner.active, planner.plan.points) { settleHeldTarget(coords, planner) }
    SettleStartHint(startHint, planner, round)
    LaunchedEffect(works.active) { if (!works.active) coords.comeBack() }
    val pickFirstMap = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { maps.import(it) } }
    val overlay = covers.covered
    // Die Karte bleibt immer eingehängt (sonst lädt sie nach jeder Rückkehr sichtbar neu). Punkt-,
    // Speichern-, Bibliotheks- und Einstellungen-Bildschirm liegen deckend darüber; Vorleser sehen nur die obere Ebene.
    val notStarted = if (track == null) RecordingRules.problem(null, recordingStatus.problem, precise = true, locationOn = true) else null
    val follow = followState(location.following, location.waitingForStartFix, location.fix, allowed = location.access != LocationAccess.NONE)
    LaunchedEffect(follow, location.fix, location.access, location.locationOn) {
        messages.onLocationChanged(follow, location.fix, location.access, location.locationOn)
    }
    var menu by rememberSaveable { mutableStateOf<OpenMenu?>(null) }
    val recording = recordingUi(
        track, points, now, recordingStatus,
        precise = location.access == LocationAccess.PRECISE,
        locationOn = location.locationOn,
        freshFix = location.fix == FixState.FRESH,
    )
    val onRecordingProblem = { action: ProblemAction ->
        when (action) {
            ProblemAction.ALLOW_LOCATION -> askResume.launch(LocationController.LOCATION_PERMISSIONS)
            ProblemAction.LOCATION_SETTINGS -> location.openLocationSettings()
            ProblemAction.STORAGE_SETTINGS -> openStorageSettings()
            ProblemAction.RESUME -> resumeRecordingService()
        }
    }
    val conditions = NoticeConditions(
        importing = maps.importing,
        notStarted = notStarted,
        gap = (recording as? RecordingUi.Active)?.gap,
        // Während der Aufzeichnung steht „Standort ausgeschaltet“ schon über der Leiste.
        banner = location.banner.takeUnless { it == LocationBanner.OFF && recording is RecordingUi.Active } ?: LocationBanner.NONE,
        status = LocationState.status(location.access, location.fix, hasMap = camera.shown != null, locationOn = location.locationOn),
        follow = follow,
        running = track != null || navigation?.view?.finished == false,
    )
    val notice = messages.shown(conditions)
    val effects = NoticeEffects(
        undo = library::undo,
        forgetUndo = library::forgetUndo,
        allowLocation = requestLocation,
        openAppSettings = location::openAppSettings,
        openLocationSettings = location::openLocationSettings,
        savePointAnyway = { saidM -> pointHere(location, messages, requestLocation, saidM, library.quickPoints::add) },
        dismissBanner = { location.bannerDismissed = true },
        clearNotStarted = RecordingHub::clear,
        problem = onRecordingProblem,
    )
    val noticePlace = rememberMessagePlace()
    MessageTouch(notice, noticePlace, uncovered = !overlay && !library.showsNotice) {
        messages.leave(it)
        library.forgetUndo(it)
    }
    val pmtiles = (camera.shown as? MapSource.Pmtiles)?.file
    val fileSources by produceState<String?>(null, pmtiles) {
        value = null
        value = pmtiles?.let { withContext(Dispatchers.IO) { PmtilesSources.read(it) } }
    }
    MapScreen(
        mapView = mapEngine.view,
        state = MapScreenState(
            hasMap = camera.shown != null,
            openAndroMaps = camera.shown?.kind == MapKind.MAPSFORGE,
            fileSources = fileSources,
            message = notice?.message,
            follow = follow,
            recording = recording,
            needle = location.needle,
        ),
        actions = MapScreenActions(
            onFollow = {
                val tap = followTap(allowed = location.access != LocationAccess.NONE, follow, location.fix)
                when (tap) {
                    FollowTap.ASK_PERMISSION -> requestLocation()
                    FollowTap.STOP -> location.stopFollowing()
                    FollowTap.FOLLOW, FollowTap.SEARCH -> location.follow()
                }
                messages.sayFollow(tap)
            },
            onNeedle = { menu = OpenMenu.ROTATION },
            onMessageClose = { notice?.let { messages.close(it, conditions, effects) } },
            onMessageAction = { notice?.let { messages.act(it, conditions, effects) } },
            onMessageTimeout = { notice?.let(messages::expire) },
            messagePlace = Modifier.messagePlace(noticePlace),
            onRecord = {
                messages.recordNeedsPrecise = false
                RecordingHub.clear()
                messages.say(null)
                // Die letzte ist noch nicht gespeichert (Speicher voll): erst sie retten, eine zweite ginge nicht.
                if (finished.shown?.saved == false) finished.retry() else firstRun.steps.start(FirstRunPurpose.RECORD)
            },
            onPauseResume = {
                when {
                    track?.state == TrackState.PAUSED -> RecordingService.send(activity, RecordingService.ACTION_RESUME)
                    // Datenbank sagt „läuft“, der Dienst steht: Der Knopf heißt „Fortsetzen“.
                    recording is RecordingUi.Active && recording.paused -> resumeRecordingService()
                    else -> RecordingService.send(activity, RecordingService.ACTION_PAUSE)
                }
            },
            onStop = { RecordingService.send(activity, RecordingService.ACTION_STOP) },
            onRecordingProblem = onRecordingProblem,
            onMenu = { menu = OpenMenu.TOOLBOX },
            onZoom = mapEngine::zoomBy,
            onQuickPoint = { pointHere(location, messages, requestLocation, save = library.quickPoints::add) },
        ),
        modifier = if (overlay) Modifier.clearAndSetSemantics {} else Modifier,
        insets = padding,
        // „Punkt auf der Karte“ liegt vor allem, das Ziel vor dem Planer; nach „Schließen“ ist er unverändert wieder da.
        work = if (mapPoint.active) mapPointWork(mapPoint, planning = works.active, moving = library.mover.move != null) else targetWork(
            coords,
            planner,
            routeFromHere,
            navigating = navigation?.view?.finished == false,
            here = location::lastPosition,
            onUsed = { messages.say(null) },
            onSavePoint = { point, name -> library.startNewPoint(point.lat, point.lon, name) },
            onDirection = { point, name -> compass.open(CompassTarget(point, name, TargetKind.MARKED)) },
            toPlanner = works::toPlanner,
        ) ?: works.openWork(routing, plannerActions()),
        navigation = navigation?.let { nav ->
            NavigationUi(
                nav,
                onStop = { NavigationService.stop(activity) },
                onClose = NavigationHub::dismiss,
                onVoice = { changeSettings(settings.copy(voice = it)) },
            )
        },
        finishedPanel = finished.shown?.let { recording ->
            {
                FinishedRecordingPanel(
                    recording,
                    FinishedRecordingActions(
                        onRename = { library.trackEdit = recording.track },
                        onContinue = finished::continueRecording,
                        onDiscard = finished::discard,
                        onRetry = finished::retry,
                        onClose = finished::dismiss,
                        onAllowLocation = { askResume.launch(LocationController.LOCATION_PERMISSIONS) },
                        onStorage = ::openStorageSettings,
                    ),
                )
            }
        },
        emptyMap = {
            FirstRunMap(
                progress = maps.importProgress,
                onGetMap = ::openMapsPage,
                onPickMap = { pickFirstMap.launch(arrayOf("*/*")) },
                onCancelImport = maps::cancelImport,
            )
        },
        mapBearing = { location.mapBearing },
        metersPerPixel = { metersPerPixel },
        onTop = !overlay,
        onOpenPanel = { closePanel = it },
        onLineArea = { camera.lineArea = it },
    )
    ShowWholeRoute(
        planner, mapPoint,
        mapReady = camera.ready && library.trackEdit == null, // kein Sprung hinter dem Formular
        navigating = navigation?.view?.finished == false,
        pointForm = { library.pointEdit != null },
        show = camera::showAll,
    )
    ParkingOverlay(padding, requestLocation) // unter dem Kompass, den sie öffnet
    MainOverlays(padding, navigation, requestLocation)
    RideOverlay(padding, recording, points, navigation, requestLocation, onRecordingProblem)
    HelpOverlay(padding, navigating = navigation != null)
    MainMenus(menu, onOpen = { menu = it }, navigating = navigation != null, recording = track, requestLocation)
    PlannerDialogs(planner)
    LibraryDialogs(library, onStorage = ::openStorageSettings)
    if (guidance.preparing != null) PreparingDialog(onCancel = guidance::cancelPreparing)
    WorkSwitchDialog(works)
    RouteFromHereDialog(routeFromHere)
    NavigationReplaceDialog(guidance.replace)
    // Ein Dialog läge vor der Hilfe, die sein „?“ öffnet; nach Zurück ist er wieder da.
    if (showProfileDialog && !help.isOpen) {
        ProfileDialog(
            onPick = { profile ->
                showProfileDialog = false
                RecordingService.send(activity, RecordingService.ACTION_START, profile)
                mapPoint.holdStill(location::follow)
                showNotificationHint()
            },
            onDismiss = { showProfileDialog = false },
        )
    }
    if (!help.isOpen) FirstRunDialog(firstRun.steps)
    CrashDialogs()
}

/** Nach einem Absturz einmal der Hinweis; der Bericht selbst öffnet sich nur auf Wunsch (V18). */
@Composable
private fun MainActivity.CrashDialogs() {
    val scope = rememberCoroutineScope()
    var notice by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { notice = withContext(Dispatchers.IO) { crashLog.hasUnseen() } }
    if (notice) {
        val close = {
            notice = false
            crashLog.markSeen()
        }
        CrashNoticeDialog(
            onOpen = {
                close()
                scope.launch { crashReport = withContext(Dispatchers.IO) { crashLog.report() } }
            },
            onDismiss = close,
        )
    }
    crashReport?.let { report ->
        CrashReportDialog(
            report,
            onShare = {
                crashReport = null
                startActivity(CrashLog.shareIntent(this, report))
            },
            onDismiss = { crashReport = null },
        )
    }
}

private fun MainActivity.plannerActions() =
    planner.actions({ location.lastPosition() }, startHint) { guidance.start(GuidanceTarget.FollowRoute(it)) }.copy(
        onSearch = search::openSearch,
        onCoordinates = coords::openEntry,
        onAnotherRound = round::another,
        onCancelSearch = {
            planner.cancelSearch()
            round.cancelSearch()
        },
        onSpot = { spot ->
            coords.showFound(spot.position, getString(R.string.elevation_spot, LiveFormat.distance(spot.distanceM), spot.altitudeM.roundToInt()))
            camera.jumpTo(spot.position)
        },
    )

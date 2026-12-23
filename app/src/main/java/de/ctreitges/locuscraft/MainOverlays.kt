package de.ctreitges.locuscraft

import android.content.ActivityNotFoundException
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.lifecycleScope
import de.ctreitges.locuscraft.backup.RestoreRunner
import de.ctreitges.locuscraft.compass.CompassTarget
import de.ctreitges.locuscraft.compass.CompassTargets
import de.ctreitges.locuscraft.compass.TargetKind
import de.ctreitges.locuscraft.coordinates.CoordinateFormat
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.guide.profileOf
import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.LibraryView
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackSummary
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.routing.files.RoutingTiles
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.CoordinateEntryScreen
import de.ctreitges.locuscraft.ui.LibraryMessageTouch
import de.ctreitges.locuscraft.ui.LibraryScreen
import de.ctreitges.locuscraft.ui.LiveCompassScreen
import de.ctreitges.locuscraft.ui.LocationShareScreen
import de.ctreitges.locuscraft.ui.PlannerSaveScreen
import de.ctreitges.locuscraft.ui.PointEditScreen
import de.ctreitges.locuscraft.ui.PointPhotoSection
import de.ctreitges.locuscraft.ui.ElevationDataActions
import de.ctreitges.locuscraft.ui.ElevationDataState
import de.ctreitges.locuscraft.ui.RoutingDataActions
import de.ctreitges.locuscraft.ui.RoutingDataState
import de.ctreitges.locuscraft.ui.Screen
import de.ctreitges.locuscraft.ui.ScreenOverlay
import de.ctreitges.locuscraft.ui.SettingsActions
import de.ctreitges.locuscraft.ui.SettingsScreen
import de.ctreitges.locuscraft.ui.SettingsState
import de.ctreitges.locuscraft.ui.TrackEditScreen
import de.ctreitges.locuscraft.ui.TrackImageScreen
import de.ctreitges.locuscraft.ui.WeatherScreen
import de.ctreitges.locuscraft.ui.WeatherSpot
import de.ctreitges.locuscraft.ui.messagePlace
import de.ctreitges.locuscraft.ui.rememberMessagePlace
import de.ctreitges.locuscraft.ui.uiState
import de.ctreitges.locuscraft.ui.settings.AppNotice
import de.ctreitges.locuscraft.ui.settings.RestoreUiActions
import de.ctreitges.locuscraft.ui.settings.RestoreUiState
import de.ctreitges.locuscraft.ui.closeLibraryMessage
import de.ctreitges.locuscraft.ui.formKey
import de.ctreitges.locuscraft.ui.newPointSaved
import de.ctreitges.locuscraft.ui.rememberPointFormDrafts
import de.ctreitges.locuscraft.weather.ApproxPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Deckende Bildschirme über der Karte (je einer: Punkt, Speichern, Planer-Speichern, Koordinaten, Mein Standort, Wetter,
 * Suche, Bibliothek, Einstellungen), darüber der Kompass; die Hilfe ([HelpOverlay]) liegt über allem.
 * Aus MainActivity herausgelöst (Todo 01a23197-02b7).
 */
@Composable
internal fun MainActivity.MainOverlays(
    padding: PaddingValues,
    navigation: NavState?,
    requestLocation: () -> Unit,
) {
    val activity = this
    val pickGeoFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { openImport(it) }
    }
    // Context7: Activity Result API — ActivityResultContracts.OpenDocumentTree (Ordnerwahl, Ergebnis Uri?).
    val pickBackupFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        backup.start(uri)
    }
    val restore = remember { RestoreRunner.get(activity) }
    val pickBackupFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> restore.check(uri) }
    // Foto am Punkt (F25): Kamera-App schreibt in eine freigegebene Datei, Fotoauswahl ohne Speicher-Berechtigung.
    // Context7: Activity Result API — TakePicture (Ergebnis Boolean), PickVisualMedia mit PickVisualMediaRequest(ImageOnly).
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved -> library.photo.onCameraResult(saved) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> library.photo.onPhotoPicked(uri) }
    // null = lädt noch: Die Bibliothek zeigt sich erst mit allem, sonst verlöre sie ihre Stelle in der Liste.
    val readFolders by remember { lib.observeFolders() }.collectAsState(initial = null)
    val readPoints by remember { lib.observePoints() }.collectAsState(initial = null)
    val folders = readFolders.orEmpty()
    val allPoints = readPoints.orEmpty()
    val pointEdit = library.pointForm
    val drafts = rememberPointFormDrafts(library.pointEdit)
    val recent = messages.recent()
    LaunchedEffect(readFolders, readPoints) {
        messages.onLibraryChanged(readFolders ?: return@LaunchedEffect, readPoints ?: return@LaunchedEffect)
    }
    // Der Kompass liegt über allem; was darunter eingehängt bleibt (Formulare behalten ihre Eingaben),
    // sehen Vorleser nicht (Review PR #29).
    Box(if (compass.isOpen || help.isOpen) Modifier.clearAndSetSemantics {} else Modifier) {
        if (pointEdit != null) {
            ScreenOverlay {
                drafts.SaveableStateProvider(pointEdit.formKey) {
                    PointEditScreen(
                        initial = PointRules.form(pointEdit.point, library.folderNameFor(pointEdit, folders, allPoints)),
                        isNew = pointEdit.isNew,
                        coordinates = CoordinateFormat.line(GeoPoint(pointEdit.point.lat, pointEdit.point.lon), settings.coordinates),
                        folders = folders.map { it.name },
                        onSave = { form ->
                            // Erst wenn er wirklich gespeichert ist: Sonst wäre bei vollem Speicher das Kreuz weg und das Formular noch da.
                            library.savePoint(pointEdit, form) {
                                if (pointEdit.isNew) newPointSaved(GeoPoint(pointEdit.point.lat, pointEdit.point.lon), mapPoint, coords)
                            }
                        },
                        // Review PR #33: während ein Foto übernommen wird, ginge es beim Speichern verloren.
                        saveEnabled = !library.photo.busy,
                        photoChanged = library.photo.busy || pointEdit.point.photo != pointEdit.savedPhoto,
                        backEnabled = !compass.isOpen,
                        onCancel = library::cancelPointEdit,
                        onDelete = if (pointEdit.isNew) null else ({ library.deletePoint(pointEdit) }),
                        modifier = Modifier.padding(padding),
                        onShare = if (pointEdit.isNew) {
                            null
                        } else {
                            { form, f -> library.share(ExportTarget.Point(PointRules.apply(pointEdit.point, form, null)), f) }
                        },
                        isHiddenFolder = { Library.isHiddenFolder(it, folders) },
                        onShowOnMap = if (pointEdit.isNew) {
                            null
                        } else {
                            { form -> if (form == null) library.showOnMap.goToPoint(pointEdit.point.id) else library.savePoint(pointEdit, form, show = true) }
                        },
                        // Ohne Karte gibt es nichts zu verschieben.
                        onMove = if (pointEdit.isNew || camera.shown == null) null else library.mover::start,
                        onCompass = { name ->
                            val p = pointEdit.point
                            compass.open(CompassTarget(GeoPoint(p.lat, p.lon), name.trim().ifEmpty { null }, TargetKind.POINT))
                        },
                        photo = {
                            PointPhotoSection(
                                photo = library.photos.file(pointEdit.point.photo),
                                busy = library.photo.busy,
                                hint = library.photo.hint,
                                onTake = {
                                    // Keine Kamera-App (Container, gesperrt): Hinweis statt Absturz, Punkt geht ohne Foto.
                                    val target = library.photo.cameraTarget()
                                    try {
                                        if (target != null) takePhoto.launch(target) else library.photo.cameraMissing()
                                    } catch (e: ActivityNotFoundException) {
                                        library.photo.cameraMissing()
                                    }
                                },
                                onPick = {
                                    try {
                                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    } catch (e: ActivityNotFoundException) {
                                        library.photo.pickerMissing()
                                    }
                                },
                                onRemove = library.photo::remove,
                            )
                        },
                    )
                }
            }
        } else if (library.trackEdit != null) {
            // Review PR #26: Formular erst mit geladener Ordnerliste zeigen (null = lädt noch). Sonst stünde nach
            // dem Drehen kurz ein leeres Ordnerfeld da, und Speichern nähme den Track aus seinem Ordner.
            val loadedFolders by remember { lib.observeFolders() }.collectAsState(initial = null)
            ScreenOverlay {
                val edit = library.trackEdit
                val editFolders = loadedFolders
                if (edit != null && editFolders != null) {
                    TrackEditScreen(
                        track = edit,
                        folders = editFolders,
                        onSave = { form -> library.saveTrackEdit(edit, form) },
                        onCancel = { library.trackEdit = null },
                        modifier = Modifier.padding(padding),
                    )
                }
            }
        } else if (planner.showsSaveScreen) {
            ScreenOverlay { PlannerSaveScreen(planner, folders, Modifier.padding(padding)) }
        } else if (coords.entering) {
            ScreenOverlay {
                CoordinateEntryScreen(coords, Modifier.padding(padding)) {
                    closeFind() // von der Suche aus geöffnet: Sie läge sonst über der Karte
                    camera.jumpTo(it)
                }
            }
        } else if (coords.sharing) {
            ScreenOverlay {
                LocationShareScreen(
                    fix = location::lastFix,
                    hasPermission = location.access != LocationAccess.NONE,
                    denied = location.denied,
                    locationOn = location.locationOn,
                    onShare = ::shareLocation,
                    onAllowLocation = requestLocation,
                    onOpenAppSettings = location::openAppSettings,
                    onLocationSettings = location::openLocationSettings,
                    onClose = coords::closeShare,
                    modifier = Modifier.padding(padding),
                )
            }
        } else if (weather.isOpen) {
            ScreenOverlay { WeatherScreen(weather, here = ::weatherSpot, visible = appVisible, modifier = Modifier.padding(padding)) }
        } else if (search.open || nearby.isOpen) {
            FindOverlay(
                padding,
                saved = messages.recent(aboveTheMap = true),
                covered = compass.isOpen || help.isOpen || ride.isOpen,
                requestLocation,
            )
        } else if (library.screen == Screen.LIBRARY && library.trackImage != null) {
            ScreenOverlay {
                library.trackImage?.let { state ->
                    TrackImageScreen(state, onShare = library::sendImage, onClose = library::closeImage, modifier = Modifier.padding(padding))
                }
            }
        } else if (library.screen == Screen.LIBRARY) {
            val savedTracks by remember { lib.observeSavedTracks() }.collectAsState(initial = null)
            val summaries by produceState(emptyMap<Long, TrackSummary>(), savedTracks) {
                savedTracks?.let { value = library.summaries(it) }
            }
            val query = library.query
            val shown = remember(readFolders, savedTracks, readPoints, summaries, query) {
                val tracks = savedTracks
                if (readFolders == null || tracks == null || readPoints == null) null
                else LibraryView.apply(Library.groups(folders, tracks, allPoints), summaries, query)
            }
            // Die Meldung sitzt fest oben auf dem Bildschirm: Sie wechselt ihren Platz nur mit ihm.
            val recentPlace = rememberMessagePlace()
            LibraryMessageTouch(
                library, messages, recent, recentPlace,
                covered = compass.isOpen || help.isOpen || ride.isOpen,
            )
            ScreenOverlay {
                LibraryScreen(
                    groups = shown,
                    query = query,
                    summaries = summaries,
                    statusText = recent?.text,
                    undo = recent?.undo,
                    ui = library.ui,
                    actions = library.actions(
                        onShowTrack = ::showTrackOnMap,
                        onFollowTrack = guidance::followTrack,
                        onImportFile = { pickGeoFile.launch(arrayOf("*/*")) },
                        onShowSpot = { t, spot ->
                            messages.say(null)
                            showSpotOnMap(t, spot)
                        },
                        onOpenInPlanner = { openInPlanner(it, navigating = navigation != null) },
                        onUndo = { messages.undo(recent, library::undo) },
                        onDismissStatus = { closeLibraryMessage(library, messages, recent) },
                    ),
                    modifier = Modifier.padding(padding).messagePlace(recentPlace),
                )
            }
        } else if (library.screen == Screen.SETTINGS) {
            // Test-Stimme freigeben, sobald die Einstellungen zugehen (Knopf oder Zurück-Geste).
            val lastCrash by produceState<String?>(null) { value = withContext(Dispatchers.IO) { crashLog.report() } }
            DisposableEffect(Unit) { onDispose { voiceTest.stop(); settingsPage = null } }
            ScreenOverlay {
                SettingsScreen(
                    state = SettingsState(
                        maps.maps, maps.active, maps.importing, recent?.takeIf { it.undo == null }?.text, routingState(),
                        AppInfo.greeting(BuildConfig.VERSION_NAME),
                        backup.uiState(),
                        app = settings,
                        voiceTest = voiceTest.status,
                        oamParts = maps.oamParts,
                        hasElevate = maps.hasElevate,
                        importProgress = maps.importProgress,
                        restore = RestoreUiState(restore.step, restore.message),
                        notice = remember { AppNotice.read(activity) },
                        elevation = ElevationDataState(
                            elevation.loaded, remember { mapEngine.position()?.center }, elevation.progress, elevation.message,
                        ),
                    ),
                    actions = SettingsActions(
                        onBack = { library.screen = Screen.MAP },
                        onSelectMap = maps::select,
                        onAddMap = ::addMap,
                        routing = RoutingDataActions(routing::download, routing::cancel, routing::delete),
                        onBackup = { pickBackupFolder.launch(null) },
                        onSendBackup = { lifecycleScope.launch { backup.send(::startActivity) } },
                        onSettings = ::changeSettings,
                        onTestVoice = { voiceTest.test(getString(R.string.settings_voice_test_text)) }, // auch bei „Ansagen aus“: prüft die Stimme
                        onSelectOam = maps::selectOam,
                        onDeletePart = maps::deletePart,
                        onGetMaps = ::openMapsPage,
                        onDeleteMap = maps::deleteMap,
                        onCancelImport = maps::cancelImport,
                        onCrashReport = lastCrash?.let { report -> { crashReport = report } },
                        restore = RestoreUiActions({ pickBackupFile.launch(arrayOf("*/*")) }, restore::confirm, restore::cancel),
                        elevation = ElevationDataActions(elevation::download, elevation::cancel, elevation::delete),
                    ),
                    modifier = Modifier.padding(padding),
                    startPage = settingsPage,
                )
            }
        }
    }
    if (compass.isOpen) {
        val target = CompassTargets.pick(
            point = compass.point,
            marked = coords.marked,
            markedName = coords.markedLabel,
            navigationLine = navigation?.view?.line,
            navigationName = navigation?.view?.title,
            plan = planner.plan.points,
        )
        val askPrecise = rememberPreciseRequest()
        Box(if (help.isOpen) Modifier.clearAndSetSemantics {} else Modifier) {
            ScreenOverlay {
                LiveCompassScreen(
                    location = location::lastLocation,
                    visible = appVisible,
                    hasPermission = location.access != LocationAccess.NONE,
                    denied = location.denied,
                    onOpenAppSettings = location::openAppSettings,
                    locationOn = location.locationOn,
                    onLocationSettings = location::openLocationSettings,
                    approximate = location.access == LocationAccess.APPROXIMATE,
                    onAllowPrecise = askPrecise,
                    staleAfterMs = LocationState.staleAfterMs(location.access),
                    target = target,
                    onAllowLocation = requestLocation,
                    onClose = compass::close,
                    modifier = Modifier.padding(padding),
                )
            }
        }
    }
}

/** Gespeicherten Track als Plan öffnen; während einer Navigation ist der Planer weggelegt. */
private fun MainActivity.openInPlanner(track: TrackEntity, navigating: Boolean) {
    if (navigating) {
        messages.say(getString(R.string.shell_blocked_navigating), whileGuided = true)
        return
    }
    library.loadPlannerPoints(track) { points ->
        library.showMap()
        works.toPlanner {
            messages.say(null)
            coords.clearTarget()
            planner.openLine(points, profileOf(track.activity))
        }
    }
}

/** Gegend für die Wetterseite, gleich hier auf 0,1° gerundet (Bedrohungsmodell W1); die Regeln stehen in [WeatherSpot.of]. */
internal fun MainActivity.weatherSpot(): WeatherSpot? = WeatherSpot.of(
    location = location.lastPosition()?.let { ApproxPlace.of(it.lat, it.lon) },
    ageMs = location.lastFixNanos()?.let { (SystemClock.elapsedRealtimeNanos() - it) / 1_000_000 },
    approximate = location.access == LocationAccess.APPROXIMATE,
    mapCenter = mapEngine.position()?.center?.let { ApproxPlace.of(it.lat, it.lon) },
)

/** Routing-Daten für die Einstellungen: Gebiet der aktiven Karte zuerst, dann weitere geladene Kacheln. */
private fun MainActivity.routingState(): RoutingDataState {
    val bounds = maps.active?.bounds
    val wanted = bounds?.let { TileName.tilesForArea(it.west, it.south, it.east, it.north) }.orEmpty()
    return RoutingDataState(RoutingTiles.entries(routing.loaded, wanted, routing.progress?.name), routing.progress, routing.message)
}

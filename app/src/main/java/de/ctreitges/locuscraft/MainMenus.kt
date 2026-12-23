package de.ctreitges.locuscraft

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.map.MapFiles
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.ui.ChoiceOption
import de.ctreitges.locuscraft.ui.ChoiceSheet
import de.ctreitges.locuscraft.ui.HillShadeSheet
import de.ctreitges.locuscraft.ui.MapModeSheet
import de.ctreitges.locuscraft.ui.MapViewActions
import de.ctreitges.locuscraft.ui.MapViewState
import de.ctreitges.locuscraft.ui.MenuTargets
import de.ctreitges.locuscraft.ui.RotationSheet
import de.ctreitges.locuscraft.ui.ToolboxSheet
import de.ctreitges.locuscraft.ui.area.AreaActions
import de.ctreitges.locuscraft.ui.area.AreaFinder
import de.ctreitges.locuscraft.ui.area.AreaMenuSheet
import de.ctreitges.locuscraft.ui.area.AreaSource
import de.ctreitges.locuscraft.ui.blockedEntries
import de.ctreitges.locuscraft.ui.planFromMenu
import de.ctreitges.locuscraft.ui.run
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Offenes Blatt über der Karte. */
internal enum class OpenMenu { TOOLBOX, ROTATION, MAPS, AREA, MODE, SHADE }

/** Menü und die Auswahlblätter der Gruppe „Karte“. */
@Composable
internal fun MainActivity.MainMenus(
    open: OpenMenu?,
    onOpen: (OpenMenu?) -> Unit,
    navigating: Boolean,
    /** Laufende oder pausierte Aufzeichnung: Ihren Weg führt „Zurück zum Start“ zurück. */
    recording: TrackEntity?,
    requestLocation: () -> Unit,
) {
    // Eigener Dateiwähler: Der in der Bibliothek hängt an deren Bildschirm.
    val pickGeoFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { openImport(it) } }
    val close = { onOpen(null) }
    when (open) {
        null -> Unit
        OpenMenu.TOOLBOX -> {
            val targets = MenuTargets(
                search, nearby, coords, works, mapPoint, weather, parking, compass, ride, library, help,
                weatherSpot = ::weatherSpot,
                clearMessage = { messages.say(null) },
                onSheet = onOpen,
                onPlanRoute = {
                    messages.say(null)
                    works.toPlanner { planFromMenu(coords, planner, location.lastPosition(), startHint) }
                },
                onImportFile = { pickGeoFile.launch(arrayOf("*/*")) },
                onBackToStart = { recording?.let { guidance.followTrack(it, reversed = true) } },
            )
            ToolboxSheet(
                blockedEntries(planner.active, navigating, hasMap = camera.shown != null, recording = recording != null),
                onPick = { it.run(targets.actions()) },
                onDismiss = close,
            )
        }
        OpenMenu.AREA -> AreaMenuSheet(
            areaFinder(), source = { withContext(Dispatchers.IO) { AreaSource.of(applicationContext, maps, routing, elevation) } }, areaActions(close), close,
        )
        OpenMenu.ROTATION -> RotationSheet(location, requestLocation, close)
        OpenMenu.MODE -> MapModeSheet(mapViewState(), mapViewActions(close))
        OpenMenu.SHADE -> HillShadeSheet(mapViewState(), mapViewActions(close))
        OpenMenu.MAPS -> {
            val active = maps.active
            val own = maps.maps.map { map ->
                ChoiceOption(map.title, (active as? MapSource.Pmtiles)?.file == map.file) { maps.select(map) }
            }
            val oam = if (maps.oamParts.isEmpty()) emptyList() else {
                listOf(ChoiceOption(MapSource.OAM_TITLE, active is MapSource.OpenAndroMaps) { maps.selectOam() })
            }
            val add = ChoiceOption(stringResource(R.string.map_add), null) { addMap() }
            ChoiceSheet(stringResource(R.string.shell_choose_map), own + oam + add, close, HelpPlace.MAPS_AND_DATA)
        }
    }
}

private fun MainActivity.areaFinder() = AreaFinder(
    hasMap = { camera.shown != null },
    isReady = { camera.ready },
    visibleBox = { if (camera.loaded) mapEngine.visibleBox() else null },
    position = mapEngine::position,
    setPosition = mapEngine::setPosition,
    here = location::lastPosition,
)

internal fun MainActivity.areaActions(close: () -> Unit) = AreaActions(
    onGetMap = {
        close()
        openMapSettings()
    },
    onShowMap = { choice -> if (choice == MapFiles.OAM_CHOICE) maps.selectOam() else maps.maps.find { it.file.name == choice }?.let(maps::select) },
    // Ohne Browser steht die Meldung auf der Karte, also muss das Blatt weg.
    onBrowser = { if (!openMapsPage()) close() },
    // Laden mit Rückfragen (Platz, WLAN) und Abbrechen baut P2-AREALOAD; in `feat/final` kommen beide nur gemeinsam.
    onLoad = {},
    onLoadAll = {},
    onCancel = {},
)

private fun MainActivity.mapViewState() =
    MapViewState(settings, oamActive = maps.active is MapSource.OpenAndroMaps, hasElevate = maps.hasElevate, demAreas = elevation.loaded.size)

private fun MainActivity.mapViewActions(close: () -> Unit) = MapViewActions(
    onSettings = ::changeSettings,
    onHelp = help::open,
    onLoadElevation = ::openMapSettings,
    onClose = close,
)

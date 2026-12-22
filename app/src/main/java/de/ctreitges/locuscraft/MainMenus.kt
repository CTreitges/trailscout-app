package de.ctreitges.locuscraft

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.map.MapRotation
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.map.RotationMode
import de.ctreitges.locuscraft.ui.ChoiceOption
import de.ctreitges.locuscraft.ui.ChoiceSheet
import de.ctreitges.locuscraft.ui.HillShadeSheet
import de.ctreitges.locuscraft.ui.MapModeSheet
import de.ctreitges.locuscraft.ui.MapViewActions
import de.ctreitges.locuscraft.ui.MapViewState
import de.ctreitges.locuscraft.ui.MenuActions
import de.ctreitges.locuscraft.ui.Screen
import de.ctreitges.locuscraft.ui.ToolboxSheet
import de.ctreitges.locuscraft.ui.blockedEntries
import de.ctreitges.locuscraft.ui.planFromMenu
import de.ctreitges.locuscraft.ui.run
import de.ctreitges.locuscraft.ui.settings.SettingsPage

/** Offenes Blatt über der Karte. */
internal enum class OpenMenu { TOOLBOX, ROTATION, MAPS, MODE, SHADE }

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
            val actions = MenuActions(
                onSearch = search::openSearch,
                onNearby = nearby::openTiles,
                onCoordinates = coords::openEntry,
                onPlanRoute = {
                    messages.say(null)
                    works.toPlanner { planFromMenu(coords, planner, location.lastPosition()) }
                },
                onRoundTrip = {
                    messages.say(null)
                    works.toRound()
                },
                onMeasure = {
                    messages.say(null)
                    works.toMeasure()
                },
                onParking = parking::open,
                onMapPoint = {
                    messages.say(null)
                    mapPoint.open()
                },
                onWeather = { weather.open(weatherSpot()) },
                onCompass = { compass.open() },
                onChooseMap = { onOpen(OpenMenu.MAPS) },
                onMode = { onOpen(OpenMenu.MODE) },
                onShade = { onOpen(OpenMenu.SHADE) },
                onRotation = { onOpen(OpenMenu.ROTATION) },
                onLibrary = { library.screen = Screen.LIBRARY },
                onImportFile = { pickGeoFile.launch(arrayOf("*/*")) },
                onShareLocation = coords::openShare,
                onHelp = help::openOverview,
                onSettings = { library.screen = Screen.SETTINGS },
                onBackToStart = { recording?.let { guidance.followTrack(it, reversed = true) } },
            )
            ToolboxSheet(
                blockedEntries(planner.active, navigating, hasMap = camera.shown != null, recording = recording != null),
                onPick = { it.run(actions) },
                onEmergency = emergency::open,
                onDismiss = close,
            )
        }
        OpenMenu.ROTATION -> ChoiceSheet(
            stringResource(R.string.shell_rotation),
            // Frei gedreht (mit zwei Fingern) ist keine Wahl: Dann ist nichts markiert.
            listOf(
                RotationMode.NORTH_UP to R.string.shell_rotation_north,
                RotationMode.COURSE_UP to R.string.shell_rotation_course,
                RotationMode.COMPASS to R.string.shell_rotation_view,
            ).map { (mode, label) ->
                ChoiceOption(stringResource(label), location.rotation == mode) {
                    location.chooseRotation(mode)
                    // Ohne Standort dreht nichts mit: wie beim Folgen nach der Erlaubnis fragen (Review PR #28).
                    if (location.access == LocationAccess.NONE && MapRotation.isAuto(mode)) requestLocation()
                }
            },
            close,
        )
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
            val add = ChoiceOption(stringResource(R.string.shell_add_map), null) { library.screen = Screen.SETTINGS }
            ChoiceSheet(stringResource(R.string.shell_choose_map), own + oam + add, close)
        }
    }
}

private fun MainActivity.mapViewState() =
    MapViewState(settings, oamActive = maps.active is MapSource.OpenAndroMaps, hasElevate = maps.hasElevate, demAreas = elevation.loaded.size)

private fun MainActivity.mapViewActions(close: () -> Unit) = MapViewActions(
    onSettings = ::changeSettings,
    onHelp = help::open,
    onLoadElevation = {
        settingsPage = SettingsPage.MAPS
        library.screen = Screen.SETTINGS
    },
    onClose = close,
)

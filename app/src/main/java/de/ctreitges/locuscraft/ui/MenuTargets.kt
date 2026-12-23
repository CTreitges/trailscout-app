package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.OpenMenu
import de.ctreitges.locuscraft.help.HelpController

/**
 * Wohin die Einträge des Menüs führen. Was die Activity selbst braucht (Dateiwähler, Standort, Navigation), kommt als
 * Funktion herein; so prüft `MenuCompleteTest` dieselbe Verdrahtung, die in der App läuft.
 */
internal class MenuTargets(
    private val search: SearchController,
    private val nearby: NearbyController,
    private val coords: CoordinatesController,
    private val works: WorkSwitch,
    private val mapPoint: MapPointController,
    private val weather: WeatherController,
    private val parking: ParkingController,
    private val compass: CompassController,
    private val ride: RideController,
    private val library: LibraryController,
    private val help: HelpController,
    private val weatherSpot: () -> WeatherSpot?,
    /** Alte Meldung wegnehmen, bevor auf der Karte etwas Neues beginnt. */
    private val clearMessage: () -> Unit,
    private val onSheet: (OpenMenu) -> Unit,
    private val onPlanRoute: () -> Unit,
    private val onImportFile: () -> Unit,
    private val onBackToStart: () -> Unit,
) {
    private fun onMap(start: () -> Unit) {
        clearMessage()
        start()
    }

    fun actions() = MenuActions(
        onSearch = search::openSearch,
        onNearby = nearby::openTiles,
        onCoordinates = coords::openEntry,
        onPlanRoute = onPlanRoute,
        onRoundTrip = { onMap { works.toRound() } },
        onMeasure = { onMap { works.toMeasure() } },
        onWeather = { weather.open(weatherSpot()) },
        onRide = ride::open,
        onParking = parking::open,
        onMapPoint = { onMap { mapPoint.open() } },
        onCompass = { compass.open() },
        onChooseMap = { onSheet(OpenMenu.MAPS) },
        onAreaData = { onSheet(OpenMenu.AREA) },
        onMode = { onSheet(OpenMenu.MODE) },
        onShade = { onSheet(OpenMenu.SHADE) },
        onRotation = { onSheet(OpenMenu.ROTATION) },
        onLibrary = { library.screen = Screen.LIBRARY },
        onImportFile = onImportFile,
        onShareLocation = coords::openShare,
        onHelp = help::openOverview,
        onSettings = { library.screen = Screen.SETTINGS },
        onBackToStart = onBackToStart,
    )
}

package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.help.HelpController

/** Ein Bildschirm, der die Karte ganz verdeckt. [close] = null: Formular mit Eingaben, „Zur Karte“ lässt es offen. */
class MapCover(val name: String, val isOpen: () -> Boolean, val close: (() -> Unit)?)

/**
 * Alle deckenden Bildschirme an einer Stelle: Daraus folgt, was Vorleser unter ihnen nicht mehr lesen, und was „Zur
 * Karte“ schließt. Ein neuer Bildschirm braucht hier eine Zeile.
 */
class MapCovers(val all: List<MapCover>) {
    val covered: Boolean get() = all.any { it.isOpen() }

    fun showMap() = all.forEach { if (it.isOpen()) it.close?.invoke() }
}

fun mapCovers(
    library: LibraryController,
    planner: PlannerController,
    coords: CoordinatesController,
    search: SearchController,
    nearby: NearbyController,
    compass: CompassController,
    ride: RideController,
    help: HelpController,
    weather: WeatherController,
    parking: ParkingController,
) = MapCovers(
    listOf(
        MapCover("Punkt-Formular", { library.pointForm != null }, close = null),
        MapCover("Track-Formular", { library.trackEdit != null }, close = null),
        MapCover("Route speichern", { planner.showsSaveScreen }, close = null),
        MapCover("Bibliothek und Einstellungen", { library.screen != Screen.MAP }) {
            // showMap schließt auch das Track-Formular; Getipptes darin soll bleiben.
            val edit = library.trackEdit
            library.showMap()
            library.trackEdit = edit
        },
        MapCover("Koordinaten", { coords.entering }, coords::closeEntry),
        MapCover("Mein Standort", { coords.sharing }, coords::closeShare),
        MapCover("In der Nähe", { nearby.isOpen }, nearby::close),
        MapCover("Ort suchen", { search.open }, search::close),
        MapCover("Kompass", { compass.isOpen }, compass::close),
        MapCover("Große Anzeige", { ride.isOpen }, ride::close),
        MapCover("Hilfe", { help.isOpen }, help::close),
        MapCover("Wetter", { weather.isOpen }, weather::close),
        MapCover("Parkplatz", { parking.isOpen }, parking::close),
    ),
)

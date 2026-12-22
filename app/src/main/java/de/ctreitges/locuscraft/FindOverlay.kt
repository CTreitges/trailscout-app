package de.ctreitges.locuscraft

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.offline.PlaceIndex
import de.ctreitges.locuscraft.search.Place
import de.ctreitges.locuscraft.ui.MapPlaces
import de.ctreitges.locuscraft.ui.NearbyActions
import de.ctreitges.locuscraft.ui.NearbyScreen
import de.ctreitges.locuscraft.ui.PlaceActions
import de.ctreitges.locuscraft.ui.Screen
import de.ctreitges.locuscraft.ui.ScreenOverlay
import de.ctreitges.locuscraft.ui.SearchScreen
import de.ctreitges.locuscraft.ui.label
import de.ctreitges.locuscraft.ui.routeToPlace
import java.io.File

/** Finden: „In der Nähe“ liegt über der Suche; Zurück führt dorthin, wo man die Art angetippt hat. */
@Composable
internal fun MainActivity.FindOverlay(padding: PaddingValues, requestLocation: () -> Unit) {
    val places = PlaceActions(onShow = ::showFound, onRoute = ::routeToFound, onSave = ::saveFound)
    ScreenOverlay {
        if (nearby.isOpen) {
            NearbyScreen(
                nearby = nearby,
                locationAllowed = location.access != LocationAccess.NONE,
                places = places,
                actions = NearbyActions(
                    onAllowLocation = requestLocation,
                    onOpenSettings = {
                        closeFind()
                        library.screen = Screen.SETTINGS
                    },
                ),
                modifier = Modifier.padding(padding),
            )
        } else {
            SearchScreen(
                search = search,
                here = location::lastPosition,
                places = places,
                onNearby = nearby::show,
                onEnterCoordinates = coords::openEntry,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

/** Suche und „In der Nähe“ schließen; laufendes Lesen und Suchen endet. */
internal fun MainActivity.closeFind() {
    nearby.close()
    search.close()
}

/** Treffer auf der Karte zeigen, unten die Leiste mit seinem Namen. */
private fun MainActivity.showFound(place: Place) {
    closeFind()
    messages.say(null)
    coords.showFound(place.point, place.name.ifEmpty { null })
    camera.jumpTo(place.point, place.zoom)
}

/** Hinführen: Route vom Standort im Planer; ohne Standort der Treffer auf der Karte mit dem Hinweis, dass ein Start fehlt. */
private fun MainActivity.routeToFound(place: Place) = works.routeTo(place.point, location::lastPosition) {
    val here = location.lastPosition()
    closeFind()
    messages.say(null)
    if (routeToPlace(place.point, place.name.ifEmpty { null }, coords, planner, here)) {
        camera.showAll(listOfNotNull(here, place.point))
    } else {
        camera.jumpTo(place.point, place.zoom)
    }
}

/** Punkt-Bildschirm mit Ort und Name; die Trefferliste bleibt darunter offen. */
private fun MainActivity.saveFound(place: Place) = library.startNewPoint(place.point.lat, place.point.lon, place.name.ifEmpty { null })

/** Ortsliste der Offline-Karte für den ersten Schritt der Suche. */
internal fun MainActivity.mapPlaces() = MapPlaces(
    maps = ::mapFiles,
    load = PlaceIndex(File(cacheDir, "places"))::load,
    kindName = { getString(it.label()) },
    here = location::lastPosition,
)

internal fun MainActivity.mapFiles(): List<File> = maps.oamParts.map { it.file }

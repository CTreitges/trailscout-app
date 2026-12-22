package de.ctreitges.locuscraft

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.offline.PlaceIndex
import de.ctreitges.locuscraft.search.Place
import de.ctreitges.locuscraft.ui.FindFrame
import de.ctreitges.locuscraft.ui.MapPlaces
import de.ctreitges.locuscraft.ui.NearbyActions
import de.ctreitges.locuscraft.ui.NearbyScreen
import de.ctreitges.locuscraft.ui.PlaceActions
import de.ctreitges.locuscraft.ui.RecentMessage
import de.ctreitges.locuscraft.ui.SearchScreen
import de.ctreitges.locuscraft.ui.closeLibraryMessage
import de.ctreitges.locuscraft.ui.label
import de.ctreitges.locuscraft.ui.routeToPlace
import java.io.File

/** Finden: „In der Nähe“ liegt über der Suche; Zurück führt dorthin, wo man die Art angetippt hat. */
@Composable
internal fun MainActivity.FindOverlay(padding: PaddingValues, saved: RecentMessage?, covered: Boolean, requestLocation: () -> Unit) {
    val places = PlaceActions(onShow = ::showFound, onRoute = ::routeToFound, onSave = ::saveFound)
    FindFrame(
        saved,
        Modifier.padding(padding),
        covered,
        onDismiss = { closeLibraryMessage(library, messages, saved) },
        onAction = { messages.undo(saved, library::undo) },
    ) {
        if (nearby.isOpen) {
            NearbyScreen(
                nearby = nearby,
                locationAllowed = location.access != LocationAccess.NONE,
                places = places,
                actions = NearbyActions(
                    onAllowLocation = requestLocation,
                    onOpenSettings = {
                        closeFind()
                        openMapSettings()
                    },
                ),
            )
        } else {
            SearchScreen(
                search = search,
                here = location::lastPosition,
                places = places,
                onNearby = nearby::show,
                onEnterCoordinates = coords::openEntry,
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

/** Hinführen: Route vom Standort oder vom gewählten Start im Planer; ohne Standort der Treffer auf der Karte mit dem Hinweis, dass ein Start fehlt. */
private fun MainActivity.routeToFound(place: Place) {
    routeToPlace(place.point, place.name.ifEmpty { null }, coords, routeFromHere, location.lastPosition()) { routed ->
        closeFind()
        messages.say(null)
        if (routed) camera.showAll(planner.plan.points) else camera.jumpTo(place.point, place.zoom)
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

package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.offline.IndexedPlaces
import de.ctreitges.locuscraft.offline.MapPlace
import de.ctreitges.locuscraft.offline.PlaceKind
import de.ctreitges.locuscraft.search.Place
import de.ctreitges.locuscraft.track.GeoPoint
import java.io.File

/** Orte einer gedachten Offline-Karte; [places] = null: keine Karte auf dem Handy. */
internal fun fakeMapPlaces(
    places: List<MapPlace>? = null,
    here: GeoPoint? = null,
    load: (List<File>, (Int) -> Unit) -> IndexedPlaces = { _, _ -> IndexedPlaces(places.orEmpty(), emptyList()) },
) = MapPlaces(
    maps = { if (places == null) emptyList() else listOf(File("/karten/test.map")) },
    load = load,
    kindName = { if (it == PlaceKind.TOWN) "Stadt" else "Dorf" },
    here = { here },
)

/** Schreibt mit, welcher Knopf welchen Treffer bekam. */
internal class RecordedActions {
    val shown = mutableListOf<Place>()
    val routed = mutableListOf<Place>()
    val saved = mutableListOf<Place>()
    val actions = PlaceActions(onShow = { shown += it }, onRoute = { routed += it }, onSave = { saved += it })
}

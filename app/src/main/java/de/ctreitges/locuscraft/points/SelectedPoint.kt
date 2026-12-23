package de.ctreitges.locuscraft.points

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Der gewählte Punkt: Die Karte zeigt ihn in jedem Fall und obenauf, auch neben einem dichten Nachbarn oder bei
 * ausgeblendetem Ordner ([de.ctreitges.locuscraft.map.MapOverlays]). An der gespeicherten Sichtbarkeit ändert das nichts.
 *
 * Gewählt ist, was zuletzt gespeichert (auch mit „Punkt hier“ und als Parkplatz), verschoben, auf der Karte angetippt oder mit „Auf der Karte zeigen“ geholt wurde.
 * Es endet mit dem nächsten gewählten Punkt, einem Tipp auf eine freie Stelle der Karte und dem Ausblenden des Punkts
 * oder seines Ordners. Drehen und Neuaufbau beenden es nicht (LibraryController sichert die Id).
 */
class SelectedPoint {
    private val chosen = MutableStateFlow<Long?>(null)

    /** Id des gewählten Punkts, null = keiner. Ein gelöschter Punkt behält sie: Nach „Rückgängig“ ist er wieder zu sehen. */
    val id: StateFlow<Long?> = chosen.asStateFlow()

    fun select(pointId: Long) {
        chosen.value = pointId
    }

    fun clear() {
        chosen.value = null
    }
}

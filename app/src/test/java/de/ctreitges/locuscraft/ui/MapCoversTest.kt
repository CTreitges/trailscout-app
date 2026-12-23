package de.ctreitges.locuscraft.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** „Zur Karte“ nach einem Import: Kein Bildschirm bleibt vor der Karte, und offene Formulare behalten ihre Eingaben. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MapCoversTest {
    private val app = ScreenBench()
    private val bench = app.bench
    private val library = app.library
    private val compass = app.compass
    private val covers = app.covers

    /** So öffnet der Nutzer jeden Bildschirm; der Name ist der aus [mapCovers]. */
    private val screens: Map<String, () -> Unit> = mapOf(
        "Bibliothek und Einstellungen" to { library.screen = Screen.SETTINGS },
        "Koordinaten" to { bench.coords.openEntry() },
        "Mein Standort" to { bench.coords.openShare() },
        "In der Nähe" to { bench.nearby.openTiles() },
        "Ort suchen" to { bench.search.openSearch() },
        "Kompass" to { compass.open() },
        "Große Anzeige" to { app.ride.open() },
        "Hilfe" to { app.help.open(HelpPlace.LIBRARY) },
        "Wetter" to { app.weather.open(null) },
        "Parkplatz" to { bench.parking.open() },
    )

    private val forms: Map<String, () -> Unit> = mapOf(
        "Punkt-Formular" to { library.startNewPoint(50.342, 6.951) },
        "Track-Formular" to { library.trackEdit = TrackEntity(id = 1, name = "Runde", startedAtMillis = 0) },
        "Route speichern" to {
            bench.planner.load(listOf(WorkBench.HERE, GeoPoint(50.35, 6.96)), RoutingProfile.HIKING)
            bench.finish()
            bench.planner.saving = true
        },
    )

    private fun open() = app.open()

    @Test
    fun everyCoverIsTestedHere() = assertEquals(covers.all.map { it.name }.toSet(), screens.keys + forms.keys)

    @Test
    fun showMapFreesTheMapFromEveryScreen() {
        val left = screens.mapNotNull { (name, show) ->
            show()
            assertTrue("$name verdeckt die Karte", covers.covered && name in open())
            covers.showMap()
            open().takeIf { it.isNotEmpty() }?.let { "$name: $it" }
        }
        assertEquals("Noch vor der Karte", emptyList<String>(), left)
    }

    @Test
    fun showMapClosesScreensLyingOnEachOther() {
        screens.values.forEach { it() }
        covers.showMap()
        assertFalse("Offen: ${open()}", covers.covered)
    }

    @Test
    fun showMapKeepsEveryForm() = forms.forEach { (name, show) ->
        show()
        library.screen = Screen.LIBRARY
        compass.open()
        covers.showMap()
        assertTrue("$name bleibt offen: ${open()}", name in open())
        assertEquals(Screen.MAP, library.screen)
        assertFalse(compass.isOpen)
    }

    @Test
    fun typedCoordinatesAreNotLost() {
        bench.coords.openEntry()
        bench.coords.edit("50.34, 6.9")
        covers.showMap()
        assertFalse(bench.coords.entering)
        bench.coords.openEntry()
        assertEquals("50.34, 6.9", bench.coords.input)
    }
}

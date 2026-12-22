package de.ctreitges.locuscraft.routing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.routing.files.RoutingAreas
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Gebietsnamen (Audit V22): jeder genannte Ort liegt wirklich in seiner Kachel, unbekannte Gebiete behalten die Gradangabe. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RoutingAreasTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    /** Landschaften stehen für einen Ort mittendrin: Eifel = Adenau, Pfalz = Kaiserslautern, Harz = Wernigerode … */
    private val places = mapOf(
        "Paris" to (48.86 to 2.35), "Reims" to (49.26 to 4.03), "Lyon" to (45.76 to 4.84),
        "Brüssel" to (50.85 to 4.35), "Amsterdam" to (52.37 to 4.90),
        "Bitburg" to (49.97 to 6.53), "Trier" to (49.76 to 6.64), "Pfalz" to (49.44 to 7.77), "Stuttgart" to (48.78 to 9.18), "Schwarzwald" to (47.99 to 7.85),
        "Eifel" to (50.38 to 6.93), "Köln" to (50.94 to 6.96), "Frankfurt" to (50.11 to 8.68), "Hamburg" to (53.55 to 9.99),
        "Jütland" to (56.45 to 9.40), "Esbjerg" to (55.47 to 8.45),
        "Nürnberg" to (49.45 to 11.08), "München" to (48.14 to 11.58), "Alpen" to (47.49 to 11.10), "Tirol" to (47.27 to 11.39),
        "Harz" to (51.83 to 10.78), "Thüringen" to (50.98 to 11.03), "Dresden" to (51.05 to 13.74), "Berlin" to (52.52 to 13.40),
        "Kopenhagen" to (55.68 to 12.57), "Göteborg" to (57.71 to 11.97),
        "Wien" to (48.21 to 16.37), "Graz" to (47.07 to 15.44),
        "Breslau" to (51.11 to 17.03), "Posen" to (52.41 to 16.93),
    )

    @Test
    fun everyNamedPlaceLiesInItsArea() {
        val seen = RoutingAreas.NAMES.keys.flatMap { tile ->
            RoutingAreas.text(resources, tile).substringAfter(": ").split(", ").onEach { place ->
                val (lat, lon) = places[place] ?: error("Ort ohne Koordinaten im Test: $place")
                assertEquals(place, tile, TileName.forPoint(lat, lon))
            }
        }
        assertEquals(places.keys, seen.toSet())
    }

    @Test
    fun otherAreasKeepTheDegrees() {
        assertEquals("35–40° Nord, 0–5° West", RoutingAreas.text(resources, "W5_N35"))
        assertEquals("kaputt", RoutingAreas.text(resources, "kaputt"))
    }
}

package de.ctreitges.locuscraft.elevation.files

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.elevation.DemTile
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Gebietsnamen der Höhendaten: jeder genannte Ort liegt wirklich in seinem Gebiet, sonst steht die Gradangabe da. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ElevationAreasTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    /** Landschaften stehen für einen Ort mittendrin: Eifel = Adenau, Westerwald = Bad Marienberg. */
    private val places = mapOf(
        "Trier" to (49.76 to 6.64), "Luxemburg" to (49.61 to 6.13), "Saarbrücken" to (49.23 to 6.99),
        "Idar-Oberstein" to (49.71 to 7.31), "Kaiserslautern" to (49.44 to 7.77),
        "Mainz" to (49.99 to 8.27), "Mannheim" to (49.49 to 8.47), "Karlsruhe" to (49.01 to 8.40),
        "Würzburg" to (49.79 to 9.95), "Heilbronn" to (49.14 to 9.22),
        "Lüttich" to (50.63 to 5.57), "Maastricht" to (50.85 to 5.69),
        "Eifel" to (50.38 to 6.93), "Aachen" to (50.78 to 6.08), "Köln" to (50.94 to 6.96),
        "Bonn" to (50.73 to 7.10), "Koblenz" to (50.36 to 7.59), "Westerwald" to (50.65 to 7.95),
        "Siegen" to (50.87 to 8.02), "Gießen" to (50.58 to 8.68), "Frankfurt" to (50.11 to 8.68),
        "Fulda" to (50.55 to 9.68), "Bad Hersfeld" to (50.87 to 9.71),
        "Duisburg" to (51.43 to 6.76), "Krefeld" to (51.33 to 6.56), "Düsseldorf" to (51.23 to 6.78),
        "Essen" to (51.46 to 7.01), "Dortmund" to (51.51 to 7.47), "Wuppertal" to (51.26 to 7.18),
        "Paderborn" to (51.72 to 8.75), "Winterberg" to (51.19 to 8.53),
        "Göttingen" to (51.53 to 9.93), "Kassel" to (51.32 to 9.50),
    )

    @Test
    fun everyNamedPlaceLiesInItsArea() {
        val seen = ElevationAreas.NAMES.keys.flatMap { area ->
            ElevationAreas.text(resources, area).split(", ").onEach { place ->
                val (lat, lon) = places[place] ?: error("Ort ohne Koordinaten im Test: $place")
                assertEquals(place, area, DemTile.forPoint(lat, lon))
            }
        }
        assertEquals(places.keys, seen.toSet())
    }

    @Test
    fun otherAreasAreNamedByDegrees() {
        assertEquals("47–48° Nord, 11–12° Ost", ElevationAreas.text(resources, "N47E011"))
        assertEquals("0–1° Süd, 0–1° West", ElevationAreas.text(resources, "S01W001"))
        assertEquals("kaputt", ElevationAreas.text(resources, "kaputt"))
    }
}

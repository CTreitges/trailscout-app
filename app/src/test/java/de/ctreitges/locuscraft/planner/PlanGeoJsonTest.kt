package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Karten-Daten des Planers: Beschriftung S/1/Z, Farben, gewählter Punkt, leere Linien. */
class PlanGeoJsonTest {
    private val a = GeoPoint(50.0, 7.0)
    private val b = GeoPoint(50.1, 7.1)
    private val c = GeoPoint(50.2, 7.2)

    @Test
    fun pointsCarryIndexLabelColorAndSelection() {
        val json = PlanGeoJson.points(RoutePlan(listOf(a, b, c), selected = 1))
        assertTrue(json.contains(""""index":0,"label":"S","color":"${PlanGeoJson.START_COLOR}","selected":false"""))
        assertTrue(json.contains(""""index":1,"label":"1","color":"${PlanGeoJson.VIA_COLOR}","selected":true"""))
        assertTrue(json.contains(""""index":2,"label":"Z","color":"${PlanGeoJson.DESTINATION_COLOR}","selected":false"""))
        assertTrue(json.contains("[7.1000000,50.1000000]")) // GeoJSON: Länge vor Breite
    }

    @Test
    fun singlePointIsTheStart() {
        val json = PlanGeoJson.points(RoutePlan(listOf(a)))
        assertTrue(json.contains(""""label":"S""""))
        assertFalse(json.contains(""""label":"Z""""))
    }

    @Test
    fun emptyLinesStayEmpty() {
        assertEquals(PlanGeoJson.EMPTY, PlanGeoJson.line(listOf(a)))
        assertEquals(PlanGeoJson.EMPTY, PlanGeoJson.offRoad(emptyList()))
        assertEquals(PlanGeoJson.EMPTY, PlanGeoJson.points(RoutePlan()))
    }

    @Test
    fun offRoadPiecesAreSeparateLines() {
        val json = PlanGeoJson.offRoad(listOf(OffRoad(a, b), OffRoad(c, b)))
        assertTrue(json.contains("""[[[7.0000000,50.0000000],[7.1000000,50.1000000]],[[7.2000000,50.2000000],[7.1000000,50.1000000]]]"""))
    }

    /** Garmin-Leitplanke: Planer-Kern ohne Android, damit er später auch außerhalb der App läuft. */
    @Test
    fun plannerCoreHasNoAndroidImports() {
        val files = File("src/main/java/de/ctreitges/locuscraft/planner").listFiles { f -> f.extension == "kt" }!!.toList()
        assertTrue(files.size >= 4)
        for (f in files) {
            val bad = f.readLines().filter { it.startsWith("import android.") || it.startsWith("import androidx.") }
            assertTrue("${f.name}: $bad", bad.isEmpty())
        }
    }
}

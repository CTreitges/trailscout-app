package de.ctreitges.locuscraft.elevation

import org.junit.Assert.assertEquals
import org.junit.Test

/** Angebotene Höhengebiete: das unter der Kartenmitte zuerst, dann die drei nächsten. */
class DemAreasTest {
    @Test
    fun offersTheAreaHereAndTheThreeNearest() {
        // Nürburg liegt im Südosten seines Gebiets.
        assertEquals(listOf("N50E006", "N50E007", "N49E006", "N49E007"), DemAreas.around(50.34, 6.95))
        assertEquals(listOf("N50E006", "N50E005", "N51E006", "N51E005"), DemAreas.around(50.8, 6.1))
    }

    @Test
    fun worksAcrossEquatorAndGreenwich() {
        assertEquals(listOf("N00E000", "N00W001", "S01E000", "S01W001"), DemAreas.around(0.2, 0.2))
    }

    @Test
    fun edgeOfTheWorldOffersOnlyRealAreas() {
        assertEquals(listOf("N89E179", "N89E178"), DemAreas.around(90.0, 179.2).filter { it.startsWith("N89") })
        assertEquals(listOf("N50E179", "N49E179"), DemAreas.around(50.2, 179.9))
    }
}

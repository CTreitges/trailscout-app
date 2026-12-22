package de.ctreitges.locuscraft.compass

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Kompass-Regeln ohne Android und ohne Netz (Garmin-Leitplanke wie der Navigations-Kern). */
class CompassPurityTest {
    @Test
    fun compassCoreHasNoAndroidOrNetworkImports() {
        val files = File("src/main/java/de/ctreitges/locuscraft/compass").listFiles { f -> f.extension == "kt" }!!.toList()
        assertTrue(files.isNotEmpty())
        val forbidden = listOf("import android.", "import androidx.", "import java.net.", "import org.maplibre.")
        for (file in files) {
            val bad = file.readLines().filter { line -> forbidden.any { line.trimStart().startsWith(it) } }
            assertTrue("${file.name}: $bad", bad.isEmpty())
        }
    }
}

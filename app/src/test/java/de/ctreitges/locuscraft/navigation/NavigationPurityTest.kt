package de.ctreitges.locuscraft.navigation

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Der Navigations-Kern bleibt ohne Android, ohne Netz und ohne Engine: so läuft er später auch auf einer Uhr
 * (Garmin-Leitplanke) und kann den Standort nicht über das Netz weitergeben (Bedrohungsmodell R9).
 */
class NavigationPurityTest {
    private val core = File("src/main/java/de/ctreitges/locuscraft/navigation")
        .listFiles { f -> f.isFile && f.extension == "kt" }!!.toList()

    @Test
    fun coreHasNoAndroidNetworkOrEngineImports() {
        assertTrue(core.size >= 3)
        val forbidden = listOf("import android.", "import androidx.", "import java.net.", "import btools.")
        for (file in core) {
            val bad = file.readLines().filter { line -> forbidden.any { line.trimStart().startsWith(it) } }
            assertTrue("${file.name}: $bad", bad.isEmpty())
        }
    }

    @Test
    fun coreHasNoFullyQualifiedAndroidOrNetworkUse() {
        val token = Regex("""(?<![\w.])(android|androidx|java\.net|btools)\.""")
        for (file in core) {
            val code = file.readLines().filterNot { it.trimStart().let { l -> l.startsWith("//") || l.startsWith("*") || l.startsWith("/*") } }
            val bad = code.filter { token.containsMatchIn(it.substringBefore("//")) }
            assertTrue("${file.name}: $bad", bad.isEmpty())
        }
    }
}

package de.ctreitges.locuscraft.routing

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Der Routing-Kern (Paket `routing`, ohne Unterpakete) bleibt ohne Android und ohne Netz: so läuft er später auch
 * außerhalb von Android (Garmin-Leitplanke) und der Standort kann ihn nicht über das Netz verlassen
 * (Bedrohungsmodell R9). Er nutzt nur die Engine-Klasse, nie den BRouter-Server (R10).
 */
class RoutingPurityTest {
    private val core = File("src/main/java/de/ctreitges/locuscraft/routing")
        .listFiles { f -> f.isFile && f.extension == "kt" }!!.toList()

    @Test
    fun coreHasNoAndroidOrNetworkImports() {
        assertTrue(core.size >= 3)
        val forbidden = listOf("import android.", "import androidx.", "import java.net.", "import btools.server.")
        for (file in core) {
            val bad = file.readLines().filter { line -> forbidden.any { line.trimStart().startsWith(it) } }
            assertTrue("${file.name}: $bad", bad.isEmpty())
        }
    }

    @Test
    fun coreHasNoFullyQualifiedAndroidOrNetworkUse() { // Review PR #13: auch ohne Import, z. B. java.net.URL(...)
        val token = Regex("""(?<![\w.])(android|androidx|java\.net|btools\.server)\.""")
        for (file in core) {
            val code = file.readLines().filterNot { it.trimStart().let { l -> l.startsWith("//") || l.startsWith("*") || l.startsWith("/*") } }
            val bad = code.filter { token.containsMatchIn(it.substringBefore("//")) }
            assertTrue("${file.name}: $bad", bad.isEmpty())
        }
    }
}

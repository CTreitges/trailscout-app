package de.ctreitges.locuscraft.area

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Das Paket `area` bleibt ohne Android und ohne Netz: Beim Öffnen des Blatts „Daten für diese Gegend“ geht nichts ins
 * Netz (data-and-guides.md A.3), und die Regeln laufen ohne Gerät (Muster `RoutingPurityTest`).
 */
class AreaPurityTest {
    @Test
    fun noAndroidAndNoNetwork() {
        val files = File("src/main/java/de/ctreitges/locuscraft/area").listFiles { f -> f.extension == "kt" }!!.toList()
        assertTrue(files.size >= 6)
        val token = Regex("""(?<![\w.])(android|androidx|java\.net|okhttp3)\.""")
        for (file in files) {
            val code = file.readLines().filterNot { it.trimStart().let { l -> l.startsWith("//") || l.startsWith("*") || l.startsWith("/*") } }
            val bad = code.filter { token.containsMatchIn(it.substringBefore("//").removePrefix("import ")) }
            assertTrue("${file.name}: $bad", bad.isEmpty())
        }
    }
}

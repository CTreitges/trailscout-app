package de.ctreitges.locuscraft.map

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Kartenschnittstelle (ADR 0001, Mapsforge Teil 1): Kartenbibliotheken werden nur in ihrem Ordner unter `map/`
 * importiert (MapLibre: `map/maplibre/`). Der Rest der App spricht mit [MapEngine] — sonst ließe sich kein zweiter
 * Kartenmotor daneben stellen.
 */
class MapEnginePurityTest {
    private val root = File("src/main/java/de/ctreitges/locuscraft")
    private val sources = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    private fun importing(prefix: String) =
        sources.filter { file -> file.readLines().any { it.trimStart().startsWith("import $prefix") } }

    /**
     * Je Kartenbibliothek: Importe nur in ihrem Ordner, und dort gibt es sie (Review PR #39: auch Mapsforge).
     * [exceptions] sind Dateien außerhalb, die ein eigener Test einschränkt.
     */
    private fun onlyInItsFolder(prefix: String, folder: String, exceptions: (File) -> Boolean = { false }) {
        val home = File(root, folder)
        val inside = importing(prefix).filter { it.parentFile == home }
        val outside = importing(prefix).filter { it.parentFile != home && !exceptions(it) }
        assertTrue("$prefix: Implementierung in $folder fehlt", inside.isNotEmpty())
        assertTrue("$prefix außerhalb von $folder: ${outside.map { it.relativeTo(root).path }}", outside.isEmpty())
    }

    @Test
    fun mapLibreIsOnlyImportedInItsFolder() {
        assertTrue(sources.size > 100)
        onlyInItsFolder("org.maplibre.", "map/maplibre")
    }

    @Test
    fun mapsforgeIsOnlyImportedInItsFolder() {
        onlyInItsFolder("org.mapsforge.", "map/mapsforge") { it.parentFile == offline }
    }

    private val offline = File(root, "offline")

    /** TF-OFFLINE: Das Paket `offline` liest Orte aus der Kartendatei, kennt aber weder Kartenansicht noch Zeichnen. */
    @Test
    fun offlinePackageUsesOnlyTheMapsforgeFileReader() {
        val allowed = Regex("""import org\.mapsforge\.(core\.(model|util)|map\.(reader|datastore))\.[\w.]+""")
        val imports = importing("org.mapsforge.").filter { it.parentFile == offline }
            .flatMap { file -> file.readLines().map { it.trim() }.filter { it.startsWith("import org.mapsforge.") } }
        assertTrue("offline liest die Karte selbst", imports.isNotEmpty())
        assertTrue("$imports", imports.all { allowed.matches(it) })
    }

    /** LGPL-3.0 verlangt den Lizenztext (und den der GPL) bei jeder Weitergabe der Bibliothek. */
    @Test
    fun mapsforgeLicenseIsShipped() {
        val notice = File("src/main/assets/licenses/NOTICE.txt").readText()
        assertTrue("Mapsforge" in notice && "AndroidSVG" in notice && "LGPL" in notice)
        assertTrue(File("src/main/assets/licenses/mapsforge-LGPL-3.0.txt").readText().contains("GNU LESSER GENERAL PUBLIC LICENSE"))
        assertTrue(File("src/main/assets/licenses/mapsforge-GPL-3.0.txt").readText().contains("GNU GENERAL PUBLIC LICENSE"))
    }

    /** Bergschatten: Die Quellen der Höhendaten verlangen ihre Nennung (`docs/maps.md`). */
    @Test
    fun elevationSourcesAreNamed() {
        val notice = File("src/main/assets/licenses/NOTICE.txt").readText()
        for (source in listOf("Mapzen", "Copernicus", "ETOPO1", "GMTED2010", "SRTM", "Digitales Geländemodell (DGM) Österreich")) {
            assertTrue("$source fehlt", source in notice)
        }
    }

    /** Die Schnittstelle selbst und die fachlichen Regeln daneben kennen keine Kartenbibliothek. */
    @Test
    fun interfaceFilesDoNotNameAMapLibrary() {
        val token = Regex("""(?<![\w.])org\.(maplibre|mapsforge)\.""")
        for (name in listOf("map/MapEngine.kt", "map/MapCamera.kt", "map/MapOverlays.kt", "location/MapLocation.kt", "location/HeadingEngine.kt", "location/LocationController.kt")) {
            val file = File(root, name)
            assertTrue("$name fehlt", file.isFile)
            val bad = file.readLines().filter { token.containsMatchIn(it) }
            assertTrue("$name: $bad", bad.isEmpty())
        }
    }
}

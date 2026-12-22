package de.ctreitges.locuscraft.search

import de.ctreitges.locuscraft.elevation.DemDownloader
import de.ctreitges.locuscraft.weather.ApproxPlace
import de.ctreitges.locuscraft.weather.BrightSkyClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier
import java.time.LocalDate

/**
 * Bedrohungsmodell R9 (erweitert mit der Ortssuche, `docs/threat-model.md`): Ins Netz gehen nur die Ortssuche
 * (Paket `search`), der Kachel-Download, der Wetterabruf (Paket `weather`, W1: nur der gerundete Ort) und der Download
 * der Höhendaten (Paket `elevation`, E1: nur der Gebietsname); die Suche kennt keinen Standort und schickt nur den
 * Suchtext.
 * Ergänzt `CoordinateFormatTest.locationLeavesTheDeviceOnlyViaTheShareButton` (Standort nur über „Teilen“).
 */
class NetworkBoundaryTest {
    private val main = File("src/main/java")
    private val searchDir = File(main, "de/ctreitges/locuscraft/search")

    /** Netz-Klassen und -Aufrufe; Kommentare zählen nicht. */
    private val network = Regex("""(?<![\w.])(java\.net|javax\.net|okhttp3|io\.ktor|android\.net\.http)\.|HttpURLConnection|\bopenConnection\(|\bSocket\(""")

    private fun code(f: File) = code(f.readLines())

    /** Zeilen ohne Kommentare: `//` am Zeilenanfang oder nach Leerraum — `"https://…"` bleibt stehen (Review PR #24). */
    private fun code(lines: List<String>) =
        lines.map { it.replace(Regex("""(^|\s)//.*$"""), "") }.filterNot { it.isBlank() || it.trimStart().startsWith("*") }

    @Test
    fun commentStrippingKeepsUrlsInCode() {
        val kept = code(listOf("""val c = URL("https://x").openConnection() // Kommentar""", "// java.net.URL", " * java.net.URL"))
        assertEquals(listOf("""val c = URL("https://x").openConnection()"""), kept)
        assertTrue(network.containsMatchIn(kept.single()))
    }

    @Test
    fun onlyKnownFilesUseTheNetwork() {
        val users = main.walkTopDown().filter { it.extension == "kt" || it.extension == "java" }
            .filter { f -> code(f).any { network.containsMatchIn(it) } }
            .map { it.relativeTo(main).invariantSeparatorsPath }.sorted().toList()
        assertEquals(
            listOf(
                "de/ctreitges/locuscraft/elevation/DemDownloader.kt",
                "de/ctreitges/locuscraft/routing/files/TileDownloader.kt",
                "de/ctreitges/locuscraft/search/PhotonClient.kt",
                "de/ctreitges/locuscraft/weather/BrightSkyClient.kt",
            ),
            users,
        )
    }

    @Test
    fun searchNeverSeesTheLocation() {
        val files = searchDir.listFiles { f -> f.extension == "kt" }!!.toList()
        assertTrue(files.size >= 3)
        val forbidden = Regex("""(?<![\w.])(android|androidx)\.|locuscraft\.location|LocationFix|lastPosition|lastFix""")
        for (f in files) {
            val bad = code(f).filter { forbidden.containsMatchIn(it) }
            assertTrue("${f.name}: $bad", bad.isEmpty())
        }
        // Die Anfrage hat keine Stelle für einen Standort: keine Bias-, Ausschnitt- oder Zoom-Parameter.
        val client = code(File(searchDir, "PhotonClient.kt")).joinToString("\n")
        assertTrue(Regex("""[?&](lat|lon|bbox|zoom|location_bias_scale|osm_tag)=""").findAll(client).none())
    }

    @Test
    fun clientTakesOnlyTheSearchText() {
        // Öffentlich ist nur search(String) — es gibt keinen Weg, dem Client Koordinaten mitzugeben.
        val methods = PhotonClient::class.java.declaredMethods.filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic }
        assertEquals(listOf("search"), methods.map { it.name })
        assertEquals(listOf(String::class.java), methods.single().parameterTypes.toList())
        // Die App baut den Client genau einmal, nur mit dem User-Agent (feste Adresse, keine Test-Adresse).
        val builds = main.walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> code(f).filter { "PhotonClient(" in it && "class PhotonClient(" !in it }.map { f.name to it.trim() } }
            .toList()
        assertEquals(builds.toString(), listOf("MainActivity.kt"), builds.map { it.first })
        assertTrue(builds.toString(), builds.single().second.endsWith("""PhotonClient("${'$'}{AppInfo.NAME}/${'$'}{BuildConfig.VERSION_NAME}")"""))
    }

    @Test
    fun appHandsTheClientOverWithoutWrapping() {
        // Review PR #24: Eine Hülle um photon.search(...) könnte den Standort an den Text hängen, ohne dass ein Test es
        // merkt. Darum bekommt der Controller die Methode selbst, und `photon` kommt sonst nirgends vor.
        val activity = code(File(main, "de/ctreitges/locuscraft/MainActivity.kt"))
        val uses = activity.filter { Regex("""\bphoton\b""").containsMatchIn(it) }.map { it.trim() }
        assertEquals(2, uses.size)
        assertTrue(uses.toString(), uses[0].startsWith("val photon = PhotonClient("))
        // TS-INTERNET: dazu nur der Netzstatus des Geräts (ja/nein), der nichts an den Client gibt.
        assertEquals("search = SearchController(lifecycleScope, photon::search, online = { NetworkState.isOnline(this) }, places = mapPlaces())", uses[1])
    }

    // --- Wetter (TF-WEATHER, W1) ---

    @Test
    fun weatherClientTakesOnlyTheRoundedPlace() {
        // Die Abfragen nehmen nur ApproxPlace (ganze Zehntelgrad) und den Tag — keine Kommazahl, keinen Text, keinen GeoPoint.
        val methods = BrightSkyClient::class.java.declaredMethods.filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic }
        assertEquals(
            mapOf("alerts" to listOf(ApproxPlace::class.java), "forecast" to listOf(ApproxPlace::class.java, LocalDate::class.java)),
            methods.associate { it.name to it.parameterTypes.toList() },
        )
        val fields = ApproxPlace::class.java.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
        assertEquals(listOf(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType), fields.map { it.type })
    }

    @Test
    fun weatherPackageHasNoWayToTheExactLocation() {
        val files = File(main, "de/ctreitges/locuscraft/weather").listFiles { f -> f.extension == "kt" }!!.toList()
        assertTrue(files.any { it.name == "BrightSkyClient.kt" })
        val forbidden = Regex("""(?<![\w.])(android|androidx)\.|locuscraft\.(location|recording|library)|LocationFix|GeoPoint|lastPosition|lastFix""")
        for (f in files) {
            val bad = code(f).filter { forbidden.containsMatchIn(it) }
            assertTrue("${f.name}: $bad", bad.isEmpty())
        }
        // Wo die App den Client baut, bekommt er nur den User-Agent: feste Adresse https://api.brightsky.dev.
        val builds = main.walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> code(f).filter { "BrightSkyClient(" in it && "class BrightSkyClient(" !in it } }.toList()
        val userAgent = """BrightSkyClient("${'$'}{AppInfo.NAME}/${'$'}{BuildConfig.VERSION_NAME}")"""
        assertEquals(builds.toString(), 1, builds.size)
        assertTrue(builds.toString(), builds.all { userAgent in it })
        assertEquals("https://api.brightsky.dev", BrightSkyClient.BASE_URL)
    }

    @Test
    fun weatherPageNeverSeesTheExactLocation() { // TF-WEATHERUI: gerundet wird beim Aufrufer, die Seite kennt nur WeatherSpot
        val exact = Regex("""LocationFix|GeoPoint|lastPosition|lastFix|lastLocation|android\.location""")
        for (name in listOf("WeatherController.kt", "WeatherScreen.kt", "WeatherSpot.kt")) {
            val bad = code(File(main, "de/ctreitges/locuscraft/ui/$name")).filter { exact.containsMatchIn(it) }
            assertTrue("$name: $bad", bad.isEmpty())
        }
    }

    // --- Höhendaten (TF-ELEV, E1) ---

    @Test
    fun elevationDownloadTakesOnlyTheAreaName() {
        // download(Name, Fortschritt) und cancel(): keine Stelle für Koordinaten; der Name kennt nur ganze Grad.
        val methods = DemDownloader::class.java.declaredMethods
            .filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic && !Modifier.isStatic(it.modifiers) }
        assertEquals(
            mapOf("download" to listOf(String::class.java, Function2::class.java), "cancel" to emptyList<Class<*>>()),
            methods.associate { it.name to it.parameterTypes.toList() },
        )
        assertEquals("https://elevation-tiles-prod.s3.amazonaws.com/skadi/", DemDownloader.BASE_URL)
        // Wo die App den Downloader baut, gibt sie keine andere Adresse mit.
        val builds = main.walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> code(f).filter { "DemDownloader(" in it && "class DemDownloader(" !in it } }.toList()
        assertTrue(builds.toString(), builds.none { "urlFor" in it })
        // Das Paket kennt weder Standort noch Android; HgtReader liest nur Dateien (siehe onlyKnownFilesUseTheNetwork).
        val files = File(main, "de/ctreitges/locuscraft/elevation").listFiles { f -> f.extension == "kt" }!!.toList()
        assertTrue(files.any { it.name == "HgtReader.kt" })
        val forbidden = Regex("""(?<![\w.])(android|androidx)\.|locuscraft\.(location|recording|library)|LocationFix|lastPosition|lastFix""")
        for (f in files) {
            val bad = code(f).filter { forbidden.containsMatchIn(it) }
            assertTrue("${f.name}: $bad", bad.isEmpty())
        }
    }

    @Test
    fun noCookieStoreOrResponseCacheIsInstalled() { // R15: sonst schickte HttpURLConnection gespeicherte Cookies mit
        val bad = main.walkTopDown().filter { it.extension == "kt" || it.extension == "java" }
            .flatMap { f -> code(f).filter { Regex("""CookieHandler|CookieManager|ResponseCache|HttpResponseCache""").containsMatchIn(it) }.map { f.name } }
            .toList()
        assertEquals(emptyList<String>(), bad)
    }
}

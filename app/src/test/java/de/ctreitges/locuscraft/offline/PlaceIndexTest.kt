package de.ctreitges.locuscraft.offline

import de.ctreitges.locuscraft.offline.PlaceMapFixture.Poi
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.logging.LogManager

/**
 * Ortsliste aus Mapsforge-Karten mit dem echten Leser (Bedrohungsmodell R30–R34). Die Messung an der echten Karte läuft
 * nur mit `TS_PLACES_MAP=<Datei.map>`.
 */
class PlaceIndexTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val cache by lazy { File(tmp.root, "cache") }
    private val index by lazy { PlaceIndex(cache) }
    private val adenau = Poi("place=town", "Adenau", 50.38233, 6.93040)
    private val nuerburg = Poi("place=village", "Nürburg", 50.34140, 6.95170)

    private fun map(vararg pois: Poi, name: String = "Eifel.map") = PlaceMapFixture.write(File(tmp.root, name), pois.toList())

    private fun indexFiles() = cache.listFiles().orEmpty().map { it.name }.sorted()

    @Before
    fun quiet() = LogManager.getLogManager().reset() // Mapsforge meldet jedes kaputte Byte einzeln

    @Test
    fun placesComeFromTheMapWithKindAndPosition() {
        val map = map(
            adenau, nuerburg, Poi("place=hamlet", "Weiler", 50.1, 7.4), Poi("place=village", null, 50.2, 7.0),
            Poi("natural=peak", "Hohe Acht", 50.38, 7.01),
        )
        val result = index.load(listOf(map))
        assertEquals(emptyList<File>(), result.unreadable)
        assertEquals(
            setOf("Adenau" to PlaceKind.TOWN, "Nürburg" to PlaceKind.VILLAGE, "Weiler" to PlaceKind.HAMLET),
            result.places.map { it.name to it.kind }.toSet(),
        )
        assertEquals("jeder Ort einmal", 3, result.places.size)
        val found = result.places.single { it.name == "Adenau" }.point
        assertTrue("$found", TrackStats.distanceMeters(found, GeoPoint(adenau.lat, adenau.lon)) < 5)
    }

    @Test
    fun secondLoadReadsTheIndexNotTheMap() {
        val map = map(adenau, nuerburg)
        assertFalse(index.isReady(listOf(map)))
        val first = index.load(listOf(map)).places
        assertTrue(index.isReady(listOf(map)))
        // Gleiche Größe und gleicher Stand, aber unlesbarer Inhalt: Die Orte können nur aus dem Index kommen.
        val stamp = map.lastModified()
        map.writeBytes(ByteArray(map.length().toInt()))
        map.setLastModified(stamp)
        val steps = mutableListOf<Int>()
        val second = PlaceIndex(cache).load(listOf(map), steps::add)
        assertEquals(first.map { it.name to it.kind }, second.places.map { it.name to it.kind })
        first.zip(second.places).forEach { (a, b) -> assertTrue(TrackStats.distanceMeters(a.point, b.point) < 0.2) }
        assertEquals("kein Aufbau, kein Fortschritt", emptyList<Int>(), steps)
    }

    @Test
    fun changedMapIsReadAgain() { // R32
        val map = map(adenau)
        index.load(listOf(map))
        map(adenau, nuerburg)
        assertEquals(listOf("Adenau", "Nürburg"), index.load(listOf(map)).places.map { it.name }.sorted())
        assertEquals("alte Liste gelöscht", 1, indexFiles().size)
    }

    @Test
    fun mapWithoutPlacesIsReportedAndNotKept() { // R30: nicht „kaputt“, aber auch nie als fertig gespeichert
        for (map in listOf(map(name = "leer.map"), map(Poi("natural=peak", "Hohe Acht", 50.38, 7.01), name = "gipfel.map"))) {
            val result = index.load(listOf(map))
            assertEquals(IndexedPlaces(emptyList(), emptyList(), withoutPlaces = listOf(map)), result)
            assertFalse(index.isReady(listOf(map)))
            assertEquals(emptyList<String>(), indexFiles())
        }
        assertEquals(IndexedPlaces(emptyList(), emptyList()), index.load(emptyList()))
    }

    @Test
    fun destroyedBlocksAreNotAFinishedEmptyMap() { // R30: Kopf heil, Kartenblöcke zerstört; Mapsforge meldet das nicht
        val good = map(adenau)
        for (damage in listOf(0xff, 0x7f, 0x00)) {
            val map = PlaceMapFixture.write(File(tmp.root, "zerstört-$damage.map"), listOf(adenau, nuerburg), damage = damage.toByte())
            val result = index.load(listOf(map, good))
            assertEquals("die heile Karte gilt weiter", listOf("Adenau"), result.places.map { it.name })
            assertEquals("$damage", listOf(map), result.unreadable + result.withoutPlaces)
            assertFalse("nicht im Cache", index.isReady(listOf(map)))
        }
    }

    @Test
    fun mapThatNeedsTooMuchMemoryIsUnreadable() { // R31: in einer eigenen Java-Maschine mit 40 MB
        val map = SmallHeapProbe.crowdedMap(File(tmp.root, "voll.map"))
        assertEquals("unreadable=[voll.map]", SmallHeapProbe.run("index", map, tmp.root))
    }

    @Test
    fun brokenMapIsReportedAndTheOthersStillWork() { // R30
        val good = map(adenau)
        val garbage = File(tmp.root, "kaputt.map").apply { writeBytes(ByteArray(5_000) { (it * 31).toByte() }) }
        val cut = File(tmp.root, "halb.map").apply { writeBytes(good.readBytes().copyOf(good.length().toInt() - 20)) }
        val headOnly = File(tmp.root, "kopf.map").apply { writeBytes("mapsforge binary OSM".toByteArray()) }
        val missing = File(tmp.root, "weg.map")
        val result = index.load(listOf(garbage, cut, good, headOnly, missing))
        assertEquals(listOf("Adenau"), result.places.map { it.name })
        assertEquals(listOf(garbage, cut, headOnly, missing), result.unreadable)
    }

    @Test
    fun anyDamagedByteNeverCrashes() { // R30: jedes Byte einmal verdreht, der Leser darf nie werfen
        val bytes = map(adenau, nuerburg).readBytes()
        val limited = PlaceIndex(cache, maxTiles = 5_000)
        for (i in bytes.indices) {
            val map = File(tmp.root, "b$i.map").apply { writeBytes(bytes.copyOf().also { it[i] = (it[i].toInt() xor 0xff).toByte() }) }
            limited.load(listOf(map))
            map.delete()
        }
    }

    @Test
    fun damagedIndexIsBuiltAgain() { // R32: jedes Byte verdreht, abgeschnitten, leer
        val map = map(adenau, nuerburg)
        val expected = index.load(listOf(map)).places.map { it.name }
        val file = cache.listFiles()!!.single()
        val good = file.readBytes()
        val damaged = good.indices.map { i -> good.copyOf().also { it[i] = (it[i].toInt() xor 0xff).toByte() } } +
            listOf(good.copyOf(good.size - 3), ByteArray(0))
        for (bytes in damaged) {
            file.writeBytes(bytes)
            assertEquals(expected, index.load(listOf(map)).places.map { it.name })
            assertTrue("Datei ist wieder heil", good.contentEquals(file.readBytes()))
        }
    }

    @Test
    fun namesAreCleanedAndImpossiblePositionsDropped() { // R33
        val map = map(
            Poi("place=village", "Ade\u202Enau\u0007", 50.3, 6.9), Poi("place=village", "\u200B \n", 50.4, 6.9),
            Poi("place=village", "Ä".repeat(200), 50.5, 6.9),
        )
        assertEquals(setOf("Adenau", "Ä".repeat(PlaceIndex.MAX_NAME)), index.load(listOf(map)).places.map { it.name }.toSet())
        assertEquals("x".repeat(PlaceIndex.MAX_NAME - 1) + "😀", PlaceIndex.cleanName("x".repeat(PlaceIndex.MAX_NAME - 1) + "😀😀"))
    }

    @Test
    fun areaTooLargeIsRefused() { // R31
        val world = PlaceMapFixture.write(File(tmp.root, "welt.map"), emptyList(), listOf(49.0, -60.0, 51.0, 60.0))
        val start = System.nanoTime()
        assertEquals(listOf(world), PlaceIndex(cache, maxTiles = 10_000).load(listOf(world)).unreadable)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 1_000)
    }

    @Test
    fun stopsAtTheLimitOfPlaces() { // R31
        val many = List(50) { Poi("place=village", "Ort $it", 50.1 + it * 0.01, 6.9) }.toTypedArray()
        assertEquals(20, PlaceIndex(cache, maxPlaces = 20).load(listOf(map(*many))).places.size)
    }

    @Test
    fun indexFileNameDoesNotContainTheMapName() { // R34
        index.load(listOf(map(adenau, name = "Mein Geheimnis.map")))
        assertTrue(indexFiles().toString(), indexFiles().single().matches(Regex("places-[0-9a-f]{24}\\.idx")))
    }

    @Test
    fun cancellingStopsTheBuildAndLeavesNoFile() { // R31
        val map = map(adenau, nuerburg)
        try {
            assertThrows(InterruptedException::class.java) {
                index.load(listOf(map)) { if (it >= 30) Thread.currentThread().interrupt() }
            }
            Thread.currentThread().interrupt() // schon vor dem Öffnen abgebrochen: nicht als kaputte Karte melden
            assertThrows(InterruptedException::class.java) { index.load(listOf(map)) }
        } finally {
            Thread.interrupted()
        }
        assertEquals(emptyList<String>(), indexFiles())
        assertEquals("danach geht es wieder", 2, index.load(listOf(map)).places.size)
    }

    @Test
    fun progressRunsOverAllMapsUpTo100() {
        val steps = mutableListOf<Int>()
        index.load(listOf(map(adenau, name = "a.map"), map(nuerburg, name = "b.map")), steps::add)
        assertEquals(0, steps.first())
        assertTrue("$steps", 50 in steps)
        assertEquals(100, steps.last())
        assertEquals(steps.sorted(), steps)
    }

    @Test
    fun unwritableCacheStillGivesPlaces() {
        val blocked = tmp.newFile("cache-ist-datei")
        assertEquals(listOf("Adenau"), PlaceIndex(blocked).load(listOf(map(adenau))).places.map { it.name })
    }

    /** Mengentest an der echten Karte; Ausgabe „Messung …“ geht in result.md. */
    @Test
    fun realMapMeasurement() {
        val path = System.getenv("TS_PLACES_MAP")
        assumeTrue("ohne TS_PLACES_MAP übersprungen", path != null)
        val map = File(path!!)
        fun usedMb() = Runtime.getRuntime().let { repeat(3) { _ -> System.gc() }; (it.totalMemory() - it.freeMemory()) / 1e6 }
        val before = usedMb()
        val t0 = System.nanoTime()
        val built = index.load(listOf(map))
        val t1 = System.nanoTime()
        val loaded = PlaceIndex(cache).load(listOf(map))
        val t2 = System.nanoTime()
        val search = PlaceSearch(loaded.places)
        val t3 = System.nanoTime()
        val hits = search.search("Adenau", GeoPoint(50.3356, 6.9475))
        val t4 = System.nanoTime()
        println("Messung Karte ${map.name} ${map.length() / 1_000_000} MB: ${built.places.size} Orte ${built.places.groupingBy { it.kind }.eachCount()}")
        println("Messung Aufbau ${(t1 - t0) / 1_000_000} ms, Laden aus Index ${(t2 - t1) / 1_000_000} ms, Vergleichstexte ${(t3 - t2) / 1_000_000} ms, Suche ${(t4 - t3) / 1000} µs")
        println("Messung Index ${cache.listFiles()!!.single().length() / 1000} kB")
        for (q in listOf("Adenau", "nurburg", "Daun", "neustadt", "Breidscheid", "Bad Neuenahr", "xqzj")) {
            println("Suche $q: " + search.search(q, GeoPoint(50.3356, 6.9475), 4).joinToString { "${it.place.name} ${it.place.kind} ${(it.distanceM!! / 100).toInt() / 10.0} km ${it.bearingDeg!!.toInt()}°" })
        }
        assertEquals(built.places.map { it.name }, loaded.places.map { it.name })
        assertTrue(built.unreadable.isEmpty())
        assertEquals("Adenau", hits.first().place.name)
        assertTrue("Orte ${built.places.size}", built.places.size in 8_500..11_000)
        println("Messung Speicher ${"%.1f".format(usedMb() - before)} MB für Orte und Suche (${built.places.size + loaded.places.size + hits.size} Einträge gehalten)")
    }
}

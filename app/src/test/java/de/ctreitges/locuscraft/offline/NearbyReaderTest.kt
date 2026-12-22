package de.ctreitges.locuscraft.offline

import de.ctreitges.locuscraft.offline.PlaceMapFixture.Area
import de.ctreitges.locuscraft.offline.PlaceMapFixture.Poi
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
 * Ziele im Umkreis mit dem echten Mapsforge-Leser. Die Messung an der echten Karte läuft nur mit
 * `TS_PLACES_MAP=<Datei.map>`.
 */
class NearbyReaderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val reader = NearbyReader()
    private val here = GeoPoint(50.36, 6.95)
    private val all = NearbyKind.entries.toSet()
    private val inn = Poi("amenity=restaurant", "Gasthaus Zur Post", 50.37, 6.95)

    private val eifel = listOf(50.0, 6.5, 50.8, 7.5) // Süd, West, Nord, Ost

    /** Karte, die überall so dicht gefüllt ist wie eine echte. Mit [lostAt] ist der Block an dieser Stelle zerstört. */
    private fun map(
        vararg pois: Poi, areas: List<Area> = emptyList(), name: String = "Eifel.map", box: List<Double> = eifel,
        filler: Int = 60, lostAt: Pair<Double, Double>? = null,
    ) = PlaceMapFixture.write(File(tmp.root, name), pois.toList(), box, areas, damage = lostAt?.let { -1 }, damagedAt = lostAt, filler = filler)

    /** Quadrat mit etwa 20 m Kantenlänge um die Mitte. */
    private fun square(tag: String, name: String?, lat: Double, lon: Double, label: Pair<Double, Double>? = null, half: Double = 0.0001) =
        Area(tag, name, listOf(lat - half to lon - half, lat - half to lon + half, lat + half to lon + half, lat + half to lon - half), label)

    private fun near(vararg maps: File, radiusM: Double = 5_000.0, kinds: Set<NearbyKind> = all, center: GeoPoint = here) =
        reader.read(maps.toList(), center, radiusM, kinds)

    private fun names(result: NearbyResult) = result.places.map { it.name }

    @Before
    fun quiet() = LogManager.getLogManager().reset() // Mapsforge meldet jedes kaputte Byte einzeln

    @Test
    fun pointsAndAreasComeSortedWithDistanceAndDirection() {
        val map = map(
            Poi("amenity=cafe", "Café Fern", 50.36, 7.00), inn,
            areas = listOf(square("amenity=biergarten", "Biergarten Süd", 50.355, 6.95)),
        )
        val result = near(map)
        assertEquals(listOf("Biergarten Süd", "Gasthaus Zur Post", "Café Fern"), names(result))
        assertEquals(listOf("biergarten", "restaurant", "cafe"), result.places.map { it.type })
        assertEquals("Süd, Nord, Ost", listOf(180L, 0L, 90L), result.places.map { Math.round(it.bearingDeg) % 360 })
        assertEquals(556.0, result.places[0].distanceM, 3.0)
        assertEquals(1_112.0, result.places[1].distanceM, 3.0)
        assertEquals(3_547.0, result.places[2].distanceM, 10.0)
        assertEquals(NearbyCoverage.COMPLETE, result.coverage)
        assertEquals(emptyList<File>(), result.unreadable)
    }

    @Test
    fun areaLiesAtItsLabelOrInTheMiddle() {
        val map = map(
            areas = listOf(
                square("amenity=restaurant", "Mitte", 50.37, 6.95, half = 0.001),
                square("amenity=restaurant", "Beschriftung", 50.38, 6.95, label = 50.3805 to 6.9504, half = 0.001),
            ),
        )
        val (middle, label) = near(map).places
        assertTrue(TrackStats.distanceMeters(middle.point, GeoPoint(50.37, 6.95)) < 1)
        assertTrue(TrackStats.distanceMeters(label.point, GeoPoint(50.3805, 6.9504)) < 1)
    }

    @Test
    fun onlyPlacesInsideTheCircleCount() {
        val map = map(inn, Poi("amenity=pub", "Kneipe", 50.40, 6.95), Poi("amenity=cafe", "Ecke", 50.376, 6.975))
        assertEquals(listOf("Gasthaus Zur Post"), names(near(map, radiusM = 2_000.0))) // Ecke: im Quadrat, nicht im Kreis
        assertEquals(listOf("Gasthaus Zur Post", "Ecke", "Kneipe"), names(near(map, radiusM = 5_000.0)))
        assertThrows(IllegalArgumentException::class.java) { near(map, radiusM = 50_000.0) }
    }

    @Test
    fun unnamedPlacesAreFoundAsPointAndAsArea() {
        val map = map(
            Poi("amenity=drinking_water", null, 50.361, 6.95),
            areas = listOf(square("amenity=shelter", null, 50.362, 6.95), square("amenity=parking", null, 50.363, 6.95)),
        )
        val places = near(map).places
        assertEquals(listOf(NearbyKind.WATER, NearbyKind.SHELTER, NearbyKind.PARKING), places.map { it.kind })
        places.forEach { assertNull(it.name) }
    }

    @Test
    fun placesThatTheMapShowsOnlyCloseUpAreFound() {
        val map = map(Poi("tourism=viewpoint", "Kaiser-Wilhelm-Turm", 50.37, 6.95, minZoom = 17))
        assertEquals(listOf("Kaiser-Wilhelm-Turm"), names(near(map)))
    }

    @Test
    fun eachKindTakesItsOwnTagsAndNothingElse() {
        val expected = mapOf(
            NearbyKind.FOOD to listOf("amenity=restaurant", "amenity=cafe", "amenity=pub", "amenity=biergarten", "amenity=fast_food", "tourism=alpine_hut"),
            NearbyKind.WATER to listOf("amenity=drinking_water", "natural=spring;drinking_water=yes"),
            NearbyKind.SHELTER to listOf("amenity=shelter", "amenity=shelter;shelter_type=weather_shelter", "tourism=wilderness_hut"),
            NearbyKind.TOILET to listOf("amenity=toilets"),
            NearbyKind.TRANSIT to listOf("highway=bus_stop", "amenity=bus_station", "railway=station", "railway=halt", "railway=tram_stop"),
            NearbyKind.PARKING to listOf("amenity=parking", "amenity=parking;access=customers"),
            NearbyKind.VIEWPOINT to listOf("tourism=viewpoint"),
            NearbyKind.MEDICAL to listOf("amenity=doctors", "amenity=pharmacy", "amenity=hospital"),
            NearbyKind.RESCUE_POINT to listOf("highway=emergency_access_point"),
            NearbyKind.DEFIBRILLATOR to listOf("emergency=defibrillator"),
        )
        assertEquals("jede Art geprüft", all, expected.keys)
        val nothing = listOf(
            "amenity=shelter;shelter_type=public_transport", "amenity=drinking_water;drinking_water=no", "natural=spring",
            "amenity=parking;access=private", "amenity=toilets;access=permit", "amenity=restaurant;access=no",
            "amenity=drinking_water;access=acc_no", "amenity=parking;access=acc_no", "amenity=bench", "railway=crossing", "highway=crossing",
        )
        val pois = (expected.values.flatten() + nothing).mapIndexed { i, tag -> Poi(tag, tag, 50.361 + i * 0.0005, 6.95) }
        val found = near(map(*pois.toTypedArray())).places
        assertEquals(expected.mapValues { it.value.toSet() }, found.groupBy({ it.kind }, { it.name }).mapValues { it.value.toSet() })
        for (kind in all) assertEquals(setOf(kind), near(map(*pois.toTypedArray()), kinds = setOf(kind)).places.map { it.kind }.toSet())
    }

    @Test
    fun aHutWithAViewCountsForBothKinds() {
        val map = map(Poi("amenity=shelter;tourism=viewpoint", "Hütte", 50.361, 6.95))
        assertEquals(setOf(NearbyKind.SHELTER, NearbyKind.VIEWPOINT), near(map).places.map { it.kind }.toSet())
    }

    @Test
    fun rescuePointCarriesItsNumber() {
        val map = map(Poi("highway=emergency_access_point;addr:housenumber=5608-528", null, 50.361, 6.95))
        assertEquals(listOf("5608-528"), names(near(map)))
    }

    @Test
    fun samePlaceAppearsOnce() {
        val map = map(
            inn, Poi("highway=bus_stop", "Kirche", 50.3610, 6.9500), Poi("highway=bus_stop", "Kirche", 50.3611, 6.9503),
            Poi("highway=bus_stop", "Markt", 50.3611, 6.9502), Poi("highway=bus_stop", "Kirche", 50.38, 6.95),
            Poi("amenity=parking", null, 50.3650, 6.95), Poi("amenity=parking", null, 50.3652, 6.95), Poi("amenity=parking", null, 50.3665, 6.95),
            areas = listOf(square("amenity=restaurant", "Gasthaus Zur Post", 50.3702, 6.95)),
        )
        // Halte beider Fahrtrichtungen liegen auch einmal 110 m auseinander
        val stops = map(Poi("highway=bus_stop", "Quiddelbach", 50.361, 6.95), Poi("highway=bus_stop", "Quiddelbach", 50.362, 6.95), name = "Halt.map")
        assertEquals(listOf("Quiddelbach"), names(near(stops)))
        val both = near(map, map(inn, name = "Nachbar.map"))
        assertEquals(listOf("Kirche", "Markt", null, null, "Gasthaus Zur Post", "Kirche"), names(both))
    }

    @Test
    fun areaAcrossATileBorderAppearsOnce() { // steht in beiden Blöcken
        val border = 7.03125 // Kachelgrenze der Stufen 10 bis 14
        val map = map(areas = listOf(square("amenity=restaurant", "Grenzwirt", 50.36, border, half = 0.0003)))
        val places = near(map, center = GeoPoint(50.36, 7.03)).places
        assertEquals(listOf("Grenzwirt"), places.map { it.name })
        assertEquals(border, places.single().point.lon, 1e-5)
    }

    @Test
    fun mapBorderAndOutsideTheMap() {
        val edge = map(Poi("amenity=pub", "Am Rand", 50.001, 6.501), Poi("amenity=cafe", "Drinnen", 50.01, 6.51))
        val atEdge = near(edge, center = GeoPoint(49.999, 6.499)) // Standort knapp außerhalb, Kreis ragt hinein
        assertEquals(listOf("Am Rand", "Drinnen"), names(atEdge))
        assertEquals(NearbyCoverage.PARTIAL, atEdge.coverage)
        val outside = near(edge, center = GeoPoint(48.0, 11.0))
        assertEquals(NearbyResult(emptyList(), NearbyCoverage.NONE, unreadable = emptyList()), outside)
        assertEquals(outside, reader.read(emptyList(), here, 2_000.0, all))
    }

    @Test
    fun nothingNearbyIsNotTheSameAsNoData() {
        val quiet = near(map(Poi("natural=tree", null, 50.361, 6.95)))
        assertEquals(NearbyResult(emptyList(), NearbyCoverage.COMPLETE, unreadable = emptyList()), quiet)
        for (damage in listOf(0xff, 0x7f, 0x00)) { // Kopf heil, Kartenblöcke zerstört; Mapsforge meldet das nicht
            val broken = PlaceMapFixture.write(File(tmp.root, "zerstört.map"), listOf(inn), damage = damage.toByte(), filler = 60)
            val result = near(broken)
            assertEquals(emptyList<NearbyPlace>(), result.places)
            assertEquals("$damage: keine Daten statt „nichts in der Nähe“", NearbyCoverage.NONE, result.coverage)
        }
    }

    // Kreis über zwei Kartenblöcke: Die Grenze liegt bei 7,03125° O, 89 m östlich des Standorts.
    private val border = GeoPoint(50.36, 7.03)
    private val rescue = Poi("highway=emergency_access_point;addr:housenumber=5608-528", null, 50.361, 7.02)
    private val west = 50.36 to 7.02
    private val east = 50.36 to 7.10

    @Test
    fun destroyedBlockHereOrAtTheEdgeMakesTheResultPartial() {
        assertEquals(NearbyCoverage.COMPLETE, near(map(rescue), center = border).coverage)
        val here = near(map(rescue, lostAt = west), center = border)
        assertEquals("nie „nichts in der Nähe“", NearbyResult(emptyList(), NearbyCoverage.PARTIAL, emptyList()), here)
        val edge = near(map(rescue, lostAt = east), center = border)
        assertEquals(listOf("5608-528"), names(edge))
        assertEquals(NearbyCoverage.PARTIAL, edge.coverage)
        val outsideTheCircle = near(map(rescue, lostAt = east), center = GeoPoint(50.36, 7.0), radiusM = 2_000.0)
        assertEquals("der Schaden liegt außerhalb", NearbyCoverage.COMPLETE, outsideTheCircle.coverage)
    }

    @Test
    fun blockTooLargeForMapsforgeMakesTheResultPartial() { // Mapsforge überspringt Blöcke ab 10 MB und meldet es nur im Log
        val huge = Poi("natural=tree", "x".repeat(17_000_000), 50.40, 6.8)
        assertEquals(NearbyResult(emptyList(), NearbyCoverage.PARTIAL, emptyList()), near(map(rescue, huge), center = border))
    }

    /** Ein genulltes Stück im Kartenblock: Mapsforge liefert Punkte ohne Merkmale und meldet nichts. In echten Karten gibt es sie nicht. */
    @Test
    fun pointWithoutTagsMeansTheMapIsDamagedThere() {
        val damaged = map(rescue, Poi("", null, 50.36, 7.05))
        val result = near(damaged, center = border)
        assertEquals("nie „kein Rettungspunkt“ als sicher", NearbyCoverage.PARTIAL, result.coverage)
        assertEquals("was lesbar ist, gilt weiter", listOf("5608-528"), names(result))
        assertEquals(listOf(damaged), result.unreadable)
    }

    @Test
    fun destroyedMapNextToAGoodOneMakesTheResultPartial() {
        val dead = PlaceMapFixture.write(File(tmp.root, "tot.map"), listOf(rescue), box = listOf(50.0, 6.5, 50.8, 7.04), damage = -1, filler = 60)
        val neighbour = map(name = "Nachbar.map", box = listOf(50.0, 7.04, 50.8, 7.5))
        for (maps in listOf(arrayOf(dead, neighbour), arrayOf(neighbour, dead))) {
            assertEquals(NearbyResult(emptyList(), NearbyCoverage.PARTIAL, emptyList()), near(*maps, center = border))
        }
    }

    @Test
    fun mapsCompleteEachOther() {
        val left = map(name = "West.map", box = listOf(50.0, 6.5, 50.8, 6.95))
        val right = map(name = "Ost.map", box = listOf(50.0, 6.95, 50.8, 7.5))
        assertEquals(NearbyCoverage.PARTIAL, near(left).coverage)
        assertEquals(NearbyCoverage.PARTIAL, near(right).coverage)
        assertEquals("Seite an Seite", NearbyCoverage.COMPLETE, near(left, right).coverage)
        val gap = map(name = "Lücke.map", box = listOf(50.0, 6.96, 50.8, 7.5))
        assertEquals("700 m Lücke", NearbyCoverage.PARTIAL, near(left, gap).coverage)
        val noWest = map(rescue, name = "ohneWest.map", lostAt = west)
        val noEast = map(rescue, name = "ohneOst.map", lostAt = east)
        val both = near(noWest, noEast, center = border)
        assertEquals("jede ersetzt den Schaden der anderen", NearbyCoverage.COMPLETE, both.coverage)
        assertEquals(listOf("5608-528"), names(both))
    }

    @Test
    fun circleBeyondTheMapIsPartialOnlyIfItReallyLeavesTheMap() {
        val map = map()
        assertEquals("Südrand in 2,2 km", NearbyCoverage.PARTIAL, near(map, center = GeoPoint(50.02, 6.95)).coverage)
        assertEquals("Kachel ragt hinaus, Kreis nicht", NearbyCoverage.COMPLETE, near(map, center = GeoPoint(50.02, 6.95), radiusM = 2_000.0).coverage)
        val outside = near(map, center = GeoPoint(49.96, 6.95)) // Standort 4,4 km außerhalb
        assertEquals(NearbyResult(emptyList(), NearbyCoverage.PARTIAL, emptyList()), outside)
    }

    /** OpenAndroMaps füllt das Rechteck um das Kartengebiet mit einer leeren Grundfläche und einzelnen langen Linien. */
    @Test
    fun emptyGroundAroundTheMapAreaIsNoData() {
        fun ground(vararg pois: Poi) = map(*pois, filler = 0, areas = listOf(
            Area("natural=nosea", null, listOf(50.0 to 6.5, 50.0 to 7.5, 50.8 to 7.5, 50.8 to 6.5)),
            Area("natural=nosea", null, listOf(50.3 to 6.9, 50.3 to 7.0, 50.42 to 7.0, 50.42 to 6.9)),
        ))
        assertEquals(NearbyResult(emptyList(), NearbyCoverage.NONE, emptyList()), near(ground()))
        val single = near(ground(inn))
        assertEquals("Ein Ziel wird nie verschwiegen", listOf("Gasthaus Zur Post"), names(single))
        assertEquals(NearbyCoverage.PARTIAL, single.coverage)
    }

    private val emergency = mapOf(
        NearbyKind.RESCUE_POINT to "highway=emergency_access_point", NearbyKind.DEFIBRILLATOR to "emergency=defibrillator", NearbyKind.MEDICAL to "amenity=pharmacy",
    )

    @Test
    fun emergencyKindsAreNeverHiddenBecauseOfAccess() {
        for ((kind, tag) in emergency) for (access in listOf("private", "no", "acc_no", "permit")) {
            val places = near(map(Poi("$tag;access=$access", "Ziel", 50.361, 6.95))).places
            assertEquals("$kind $access", listOf(kind to NearbyAccess.RESTRICTED), places.map { it.kind to it.access })
        }
    }

    @Test
    fun accessIsPassedOn() {
        val expected = mapOf(
            "" to NearbyAccess.UNKNOWN, ";access=yes" to NearbyAccess.FREE, ";access=permissive" to NearbyAccess.FREE,
            ";access=destination" to NearbyAccess.RESTRICTED, ";access=customers" to NearbyAccess.RESTRICTED,
        )
        for ((tag, access) in expected) {
            assertEquals(tag, listOf(access), near(map(Poi("amenity=toilets$tag", null, 50.361, 6.95))).places.map { it.access })
        }
    }

    @Test
    fun restrictedPlaceDoesNotHideAFreeOneNearby() {
        val aed = "emergency=defibrillator"
        fun access(first: String, second: String) = // 22 m auseinander, der erste ist näher
            near(map(Poi(aed + first, null, 50.3610, 6.95), Poi(aed + second, null, 50.3612, 6.95))).places.map { it.access }
        assertEquals(listOf(NearbyAccess.RESTRICTED, NearbyAccess.FREE), access(";access=private", ";access=permissive"))
        assertEquals(listOf(NearbyAccess.RESTRICTED, NearbyAccess.UNKNOWN), access(";access=private", ""))
        assertEquals("das freie genügt", listOf(NearbyAccess.FREE), access(";access=permissive", ";access=private"))
        assertEquals("dasselbe Gerät", listOf(NearbyAccess.RESTRICTED), access(";access=private", ";access=private"))
    }

    @Test
    fun brokenMapIsReportedAndTheOthersStillWork() {
        val good = map(inn)
        val garbage = File(tmp.root, "kaputt.map").apply { writeBytes(ByteArray(5_000) { (it * 31).toByte() }) }
        val cut = File(tmp.root, "halb.map").apply { writeBytes(good.readBytes().copyOf(good.length().toInt() - 20)) }
        val missing = File(tmp.root, "weg.map")
        val result = near(garbage, cut, good, missing)
        assertEquals(listOf("Gasthaus Zur Post"), names(result))
        assertEquals(listOf(garbage, cut, missing), result.unreadable)
    }

    @Test
    fun anyDamagedByteNeverCrashes() {
        val bytes = map(inn, areas = listOf(square("amenity=shelter", "Hütte", 50.362, 6.95, label = 50.362 to 6.95)), filler = 0).readBytes()
        for (i in bytes.indices) for (mask in listOf(0xff, 0x80, 0x01)) {
            val map = File(tmp.root, "b.map").apply { writeBytes(bytes.copyOf().also { it[i] = (it[i].toInt() xor mask).toByte() }) }
            near(map, radiusM = 2_000.0).places.forEach { assertTrue("$i: $it", it.distanceM <= 2_000.0) }
        }
    }

    @Test
    fun mapThatNeedsTooMuchMemoryIsUnreadable() { // in einer eigenen Java-Maschine mit 40 MB
        val map = SmallHeapProbe.crowdedMap(File(tmp.root, "voll.map"))
        assertEquals("unreadable=[voll.map]", SmallHeapProbe.run("nearby", map, tmp.root))
    }

    @Test
    fun atTheLimitTheNearestStay() {
        val many = List(60) { Poi("amenity=cafe", "Café $it", 50.36 + it * 0.002, 6.95) }.shuffled(java.util.Random(1))
        val result = NearbyReader(maxPlaces = 20).read(listOf(map(*many.toTypedArray())), here, 15_000.0, all)
        assertEquals("das Fernste fehlt", NearbyCoverage.PARTIAL, result.coverage)
        val found = result.places
        assertTrue("${found.size}", found.size in 20..45)
        assertEquals(List(20) { "Café $it" }, found.take(20).map { it.name })
    }

    @Test
    fun cancellingStopsReading() {
        val map = map(inn)
        try {
            Thread.currentThread().interrupt()
            assertThrows(InterruptedException::class.java) { near(map) }
        } finally {
            Thread.interrupted()
        }
        assertEquals("danach geht es wieder", listOf("Gasthaus Zur Post"), names(near(map)))
    }

    @Test
    fun namesAreCleaned() {
        val map = map(Poi("amenity=cafe", "Ca\u202Efé\u0007", 50.361, 6.95), Poi("amenity=pub", "\u200B \n", 50.363, 6.95))
        assertEquals(listOf("Café", null), names(near(map)))
    }

    /** Mengentest an der echten Karte; Ausgabe „Messung …“ geht in result.md. */
    @Test
    fun realMapMeasurement() {
        val path = System.getenv("TS_PLACES_MAP")
        assumeTrue("ohne TS_PLACES_MAP übersprungen", path != null)
        val map = File(path!!)
        for (radius in listOf(2_000.0, 5_000.0, 15_000.0)) {
            val times = mutableListOf<Long>()
            lateinit var result: NearbyResult
            repeat(5) {
                val t0 = System.nanoTime()
                result = near(map, radiusM = radius)
                times += (System.nanoTime() - t0) / 1_000_000
            }
            assertEquals(NearbyCoverage.COMPLETE, result.coverage)
            assertEquals(emptyList<File>(), result.unreadable)
            assertEquals(result.places.sortedBy { it.distanceM }, result.places)
            println("Messung ${(radius / 1000).toInt()} km: ${result.places.size} Ziele ${result.places.groupingBy { it.kind }.eachCount().toSortedMap()}, Dauer erster/weitere $times ms")
            if (radius == 5_000.0) {
                for ((kind, places) in result.places.groupBy { it.kind }) {
                    println("Nächste $kind: " + places.take(4).joinToString { "${it.name ?: "ohne Namen"} (${it.type}) ${it.distanceM.toInt()} m ${it.bearingDeg.toInt()}°" })
                }
            }
            if (radius == 15_000.0) {
                val counts = result.places.groupingBy { it.kind }.eachCount()
                assertEquals("jede Art kommt vor", all, counts.keys)
                assertTrue("Einkehr ${counts[NearbyKind.FOOD]}", counts.getValue(NearbyKind.FOOD) in 60..400)
                val rescue = result.places.filter { it.kind == NearbyKind.RESCUE_POINT }
                println("Messung Rettungspunkte mit Nummer: ${rescue.count { it.name != null }} von ${rescue.size}")
                assertTrue("fast alle mit Nummer", rescue.count { it.name != null } > rescue.size * 0.9)
            }
        }
        val koblenz = GeoPoint(50.3507, 7.5886)
        val t0 = System.nanoTime()
        val city = near(map, radiusM = 15_000.0, center = koblenz)
        println("Messung Koblenz 15 km: ${city.places.size} Ziele, ${(System.nanoTime() - t0) / 1_000_000} ms")
        val station = city.places.first { it.type == "station" }
        println("Nächster Bahnhof: ${station.name} ${station.distanceM.toInt()} m")
        assertTrue("Hauptbahnhof ${station.name} ${station.distanceM}", station.name!!.contains("Koblenz") && station.distanceM < 500)
        assertEquals(NearbyCoverage.COMPLETE, city.coverage)
        val gate = near(map, kinds = setOf(NearbyKind.RESCUE_POINT), center = GeoPoint(49.27304, 8.49329)).places.first()
        println("Messung Rettungspunkt hinter privater Schranke: ${gate.name} in ${gate.distanceM.toInt()} m, Zugang ${gate.access}")
        assertEquals("KA-1098" to NearbyAccess.RESTRICTED, gate.name to gate.access)
        val beyond = mapOf("Aachen" to GeoPoint(50.776, 6.084), "Trier" to GeoPoint(49.757, 6.641), "leere Ecke" to GeoPoint(49.0, 6.1))
            .mapValues { (_, at) -> near(map, center = at).coverage }
        println("Messung Abdeckung 5 km: $beyond")
        assertEquals("Trier liegt mitten in der Karte", NearbyCoverage.COMPLETE, beyond["Trier"])
        assertTrue("$beyond", beyond["Aachen"] != NearbyCoverage.COMPLETE && beyond["leere Ecke"] != NearbyCoverage.COMPLETE)
        val food = near(map, radiusM = 15_000.0, kinds = setOf(NearbyKind.FOOD))
        assertTrue("Gasthaus als Fläche", food.places.any { it.name == "Zur Nürburg" })
        assertEquals("kein Haus doppelt", 1, food.places.count { it.name == "Zur Nürburg" })
    }
}

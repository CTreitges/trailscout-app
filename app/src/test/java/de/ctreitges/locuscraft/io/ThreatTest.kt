package de.ctreitges.locuscraft.io

import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.GeoFixtures.ok
import de.ctreitges.locuscraft.io.GeoFixtures.read
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Je Bedrohung aus `threats.md` ein Test (T1–T6, T10, T16; T4 auch in [ExportFilesTest]). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ThreatTest {
    private val gpxNs = "http://www.topografix.com/GPX/1/1"

    @Test
    fun externalEntityIsRejected() { // T1
        val secret = File.createTempFile("secret", ".txt").apply { writeText("GEHEIM"); deleteOnExit() }
        val xxe = """<?xml version="1.0"?>
            <!DOCTYPE gpx [<!ENTITY xxe SYSTEM "${secret.toURI()}">]>
            <gpx xmlns="$gpxNs"><wpt lat="1" lon="2"><name>&xxe;</name></wpt></gpx>"""
        assertEquals(GeoRead.Failed(GeoError.UNSAFE), read(xxe))
    }

    @Test
    fun billionLaughsIsRejectedQuickly() { // T2
        val entities = (1..10).joinToString("\n") { i ->
            val prev = if (i == 1) "lol" else "&lol${i - 1};"
            "<!ENTITY lol$i \"${List(10) { prev }.joinToString("")}\">"
        }
        val bomb = """<?xml version="1.0"?>
            <!DOCTYPE kml [<!ENTITY lol "lol">
            $entities
            ]>
            <kml xmlns="http://www.opengis.net/kml/2.2"><Placemark><name>&lol10;</name><Point><coordinates>7,50</coordinates></Point></Placemark></kml>"""
        val start = System.nanoTime()
        assertEquals(GeoRead.Failed(GeoError.UNSAFE), read(bomb))
        assertTrue("dauerte zu lange", (System.nanoTime() - start) / 1_000_000 < 2_000)
    }

    @Test
    fun zipBombIsRejected() { // T3: 40 MB Nullen (gepackt ≈ 40 KB) vor der KML
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("bomb.bin"))
            val chunk = ByteArray(1024 * 1024)
            repeat(40) { zip.write(chunk) }
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("doc.kml"))
            zip.write(GeoFixtures.FOREIGN_KML.toByteArray())
            zip.closeEntry()
        }
        val bytes = out.toByteArray()
        assertTrue("Bombe muss klein gepackt sein", bytes.size < 1_000_000)
        assertEquals(GeoRead.Failed(GeoError.TOO_LARGE), read(bytes))
    }

    @Test
    fun zipEntryWithTraversalPathIsNeverWritten() { // T4
        val name = "zipslip-${System.nanoTime()}.kml"
        val bytes = GeoFixtures.zip("../../$name" to GeoFixtures.FOREIGN_KML.toByteArray())
        val r = read(bytes)
        // Android 14+ lehnt „..“ in ZipInputStream ab, ältere lesen den Eintrag nur als Text — geschrieben wird nie etwas.
        assertTrue("$r", r == GeoRead.Failed(GeoError.UNREADABLE) || r is GeoRead.Ok)
        val cwd = File(".").absoluteFile
        listOf(cwd, cwd.parentFile, cwd.parentFile?.parentFile, File(System.getProperty("java.io.tmpdir").orEmpty()))
            .filterNotNull()
            .forEach { assertFalse("Datei in $it", File(it, name).exists()) }
    }

    @Test
    fun oversizedInputIsRejected() { // T5: unendlicher Strom, bricht bei MAX_BYTES ab
        val head = "<gpx xmlns=\"$gpxNs\"><wpt lat=\"1\" lon=\"2\"><name>x</name></wpt><!--".toByteArray()
        val endless = object : InputStream() {
            var pos = 0L
            override fun read(): Int = if (pos < head.size) head[pos++.toInt()].toInt() else { pos++; ' '.code }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                for (i in 0 until len) b[off + i] = read().toByte()
                return len
            }
        }
        assertEquals(GeoRead.Failed(GeoError.TOO_LARGE), GeoFileReader.read { endless })
        assertTrue(endless.pos <= GeoLimits.MAX_BYTES + 1024 * 1024)
    }

    @Test
    fun tooManyTrackPointsIsRejected() { // T5
        val sb = StringBuilder("<gpx xmlns=\"$gpxNs\"><trk><trkseg>")
        repeat(GeoLimits.MAX_TRACK_POINTS + 1) { sb.append("<trkpt lat=\"1\" lon=\"2\"/>") }
        sb.append("</trkseg></trk></gpx>")
        assertEquals(GeoRead.Failed(GeoError.TOO_LARGE), read(sb.toString()))
    }

    @Test
    fun tooManyWaypointsIsRejected() { // T5
        val sb = StringBuilder("<gpx xmlns=\"$gpxNs\">")
        repeat(GeoLimits.MAX_WAYPOINTS + 1) { sb.append("<wpt lat=\"1\" lon=\"2\"/>") }
        sb.append("</gpx>")
        assertEquals(GeoRead.Failed(GeoError.TOO_LARGE), read(sb.toString()))
    }

    @Test
    fun longTextsAreCut() { // T6
        val long = "x".repeat(GeoLimits.MAX_NOTE * 3)
        val doc = ok("<gpx xmlns=\"$gpxNs\"><wpt lat=\"1\" lon=\"2\"><name>$long</name><desc>$long</desc></wpt></gpx>").document
        assertEquals(GeoLimits.MAX_NAME, doc.waypoints.single().name.length)
        assertEquals(GeoLimits.MAX_NOTE, doc.waypoints.single().note.length)
    }

    @Test
    fun invalidCoordinatesAreSkipped() { // T10
        val doc = ok(
            """<gpx xmlns="$gpxNs">
              <wpt lat="NaN" lon="2"/><wpt lat="91" lon="2"/><wpt lat="abc" lon="2"/><wpt lon="2"/>
              <wpt lat="1e308" lon="Infinity"/><wpt lat="45" lon="-180"><name>gut</name></wpt>
              <trk><trkseg><trkpt lat="1" lon="181"/><trkpt lat="1" lon="2"/></trkseg></trk></gpx>""",
        ).document
        assertEquals(listOf("gut"), doc.waypoints.map { it.name })
        assertEquals(1, doc.tracks.single().pointCount)
        assertEquals(6, doc.skipped)
    }

    @Test
    fun invalidKmlCoordinatesAreSkipped() { // T10
        val doc = ok(
            """<kml xmlns="http://www.opengis.net/kml/2.2"><Placemark><LineString><coordinates>
              7,50 x,y 7.1 200,50 7.2,50.2,abc</coordinates></LineString></Placemark></kml>""",
        ).document
        assertEquals(listOf(GeoPosition(50.0, 7.0), GeoPosition(50.2, 7.2)), doc.tracks.single().segments.single())
        assertEquals(3, doc.skipped)
    }

    @Test
    fun endlessCoordinateTupleIsRejected() { // T5/T6: ein „Tupel“ ohne Leerraum wird nicht unbegrenzt gesammelt
        val kml = "<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Placemark><LineString><coordinates>" +
            "7".repeat(1_000_000) + "</coordinates></LineString></Placemark></kml>"
        assertEquals(GeoRead.Failed(GeoError.UNREADABLE), read(kml))
    }

    @Test
    fun deepNestingIsRejected() { // T16
        val depth = 10_000
        val kml = "<kml xmlns=\"http://www.opengis.net/kml/2.2\">" + "<Folder>".repeat(depth) +
            "<Placemark><Point><coordinates>7,50</coordinates></Point></Placemark>" + "</Folder>".repeat(depth) + "</kml>"
        assertEquals(GeoRead.Failed(GeoError.TOO_LARGE), read(kml))
        val geo = "<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Placemark>" + "<MultiGeometry>".repeat(depth) +
            "<Point><coordinates>7,50</coordinates></Point>" + "</MultiGeometry>".repeat(depth) + "</Placemark></kml>"
        assertEquals(GeoRead.Failed(GeoError.TOO_LARGE), read(geo))
    }

    @Test
    fun deepGpxExtensionsAreSkippedWithoutRecursion() { // T16 für GPX: Überspringen ist eine Schleife
        val depth = 50_000
        val gpx = "<gpx xmlns=\"$gpxNs\"><extensions>" + "<a>".repeat(depth) + "</a>".repeat(depth) +
            "</extensions><wpt lat=\"1\" lon=\"2\"/></gpx>"
        assertEquals(1, ok(gpx).document.waypoints.size)
    }
}

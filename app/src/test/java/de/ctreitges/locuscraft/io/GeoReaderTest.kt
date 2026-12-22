package de.ctreitges.locuscraft.io

import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.GeoFixtures.ok
import de.ctreitges.locuscraft.io.GeoFixtures.read
import de.ctreitges.locuscraft.library.TrackActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant

/** Leser mit selbst geschriebenen Fremddateien (T7, T13): fremde Erweiterungen, Namensräume, kaputte Dateien. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class GeoReaderTest {
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    @Test
    fun foreignGpxExtensionsAreSkipped() {
        val r = ok(GeoFixtures.FOREIGN_GPX)
        assertEquals(GeoFormat.GPX, r.format)
        val doc = r.document
        assertEquals("Ahrtal & Umgebung", doc.name)
        assertEquals(
            listOf(GeoWaypoint("Brücke", 50.517, 7.008, 210.0, "über die Ahr", "Bridge")),
            doc.waypoints,
        )
        assertEquals(1, doc.tracks.size)
        val t = doc.tracks[0]
        assertEquals("Rotweinwanderweg", t.name)
        assertEquals(TrackActivity.WALK, t.activity)
        assertEquals(
            listOf(
                listOf(
                    GeoPosition(50.517, 7.008, ms("2026-05-01T08:00:00Z"), 210.0),
                    GeoPosition(50.518, 7.009, ms("2026-05-01T08:00:05Z"), null),
                ),
                listOf(
                    GeoPosition(50.519, 7.01, ms("2026-05-01T08:10:00Z"), null), // ohne Zone = UTC
                    GeoPosition(50.52, 7.011, null, null), // kaputte Zeit/Höhe → leer, Punkt bleibt
                ),
            ),
            t.segments,
        )
    }

    @Test
    fun gpx10WithoutNamespaceAndRouteIsRead() {
        val doc = ok(
            """<?xml version="1.0"?><gpx version="1.0"><rte><name>Plan</name>
              <rtept lat="50.1" lon="7.1"/><rtept lat="50.2" lon="7.2"/></rte></gpx>""",
        ).document
        assertEquals(1, doc.tracks.size)
        assertEquals("Plan", doc.tracks[0].name)
        assertEquals(2, doc.tracks[0].pointCount)
    }

    /** Review Teil 5: GPX 1.0 hat den Dateinamen direkt unter `gpx` (ohne metadata). */
    @Test
    fun gpx10NameUnderRootIsRead() {
        val doc = ok(
            """<gpx version="1.0" xmlns="http://www.topografix.com/GPX/1/0"><name>Eifelsteig</name>
              <wpt lat="50.1" lon="7.1"><name>A</name></wpt></gpx>""",
        ).document
        assertEquals("Eifelsteig", doc.name)
    }

    @Test
    fun foreignKmlIsReadFlat() {
        val r = ok(GeoFixtures.FOREIGN_KML)
        assertEquals(GeoFormat.KML, r.format)
        val doc = r.document
        assertEquals("Eifel-Tour", doc.name)
        assertEquals(
            listOf(
                GeoWaypoint("Gipfel", 50.3876543, 7.0123456, 747.0, "Hohe <b>Acht</b>"),
                GeoWaypoint("See", 50.4, 7.1, null, ""),
            ),
            doc.waypoints,
        )
        assertEquals(1, doc.tracks.size) // Polygon wird übersprungen
        assertEquals(
            listOf(
                listOf(GeoPosition(50.0, 7.0, null, 300.0), GeoPosition(50.001, 7.001, null, 301.0), GeoPosition(50.002, 7.002)),
                listOf(GeoPosition(50.01, 7.01), GeoPosition(50.011, 7.011)),
            ),
            doc.tracks[0].segments,
        )
    }

    /** Google-Earth-Aufzeichnung: gx:Track mit Zeiten (when) und gx:coord, auch in gx:MultiTrack. */
    @Test
    fun gxTrackWithTimesIsRead() {
        val doc = ok(
            """<kml xmlns="http://www.opengis.net/kml/2.2" xmlns:gx="http://www.google.com/kml/ext/2.2"><Document>
              <Placemark><name>Aufzeichnung</name><gx:MultiTrack>
                <gx:Track>
                  <when>2026-05-01T08:00:00Z</when><when>2026-05-01T08:00:10Z</when><when>2026-05-01T08:00:20Z</when>
                  <gx:coord>7.0 50.0 300</gx:coord><gx:coord>999 50.0</gx:coord><gx:coord>7.002 50.002</gx:coord>
                  <ExtendedData/>
                </gx:Track>
                <gx:Track><gx:coord>7.1 50.1</gx:coord><gx:coord>7.2 50.2</gx:coord></gx:Track>
              </gx:MultiTrack></Placemark></Document></kml>""",
        ).document
        assertEquals(
            listOf(
                listOf(GeoPosition(50.0, 7.0, ms("2026-05-01T08:00:00Z"), 300.0), GeoPosition(50.002, 7.002, ms("2026-05-01T08:00:20Z"))),
                listOf(GeoPosition(50.1, 7.1), GeoPosition(50.2, 7.2)),
            ),
            doc.tracks.single().segments,
        )
        assertEquals(1, doc.skipped)
    }

    /** Koordinaten über Text-, CDATA- und Kommentar-Grenzen hinweg (Parser liefert mehrere Textstücke). */
    @Test
    fun kmlCoordinatesAcrossTextChunks() {
        val doc = ok(
            """<kml xmlns="http://www.opengis.net/kml/2.2"><Placemark><LineString><coordinates>7.0,5<![CDATA[0.0 7.1]]>,50.1<!-- x -->,12 7.2&#44;50.2</coordinates></LineString></Placemark></kml>""",
        ).document
        assertEquals(
            listOf(GeoPosition(50.0, 7.0), GeoPosition(50.1, 7.1, null, 12.0), GeoPosition(50.2, 7.2)),
            doc.tracks.single().segments.single(),
        )
    }

    @Test
    fun kmzWithDocKmlAndImagesIsRead() {
        val bytes = GeoFixtures.zip(
            "files/photo.jpg" to ByteArray(10_000) { it.toByte() },
            "doc.kml" to GeoFixtures.FOREIGN_KML.toByteArray(),
        )
        val r = ok(bytes)
        assertEquals(GeoFormat.KMZ, r.format)
        assertEquals(2, r.document.waypoints.size)
        assertEquals(1, r.document.tracks.size)
    }

    @Test
    fun kmzWithoutKmlIsUnknownFormat() {
        assertEquals(GeoRead.Failed(GeoError.UNKNOWN_FORMAT), read(GeoFixtures.zip("a.txt" to "x".toByteArray())))
    }

    @Test
    fun truncatedGpxFails() {
        val cut = GeoFixtures.FOREIGN_GPX.substring(0, GeoFixtures.FOREIGN_GPX.length / 2)
        assertEquals(GeoRead.Failed(GeoError.UNREADABLE), read(cut))
    }

    @Test
    fun notXmlFails() {
        assertEquals(GeoRead.Failed(GeoError.UNREADABLE), read(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x00, 0x10)))
        assertEquals(GeoRead.Failed(GeoError.UNREADABLE), read(""))
    }

    @Test
    fun unknownRootFails() {
        assertEquals(GeoRead.Failed(GeoError.UNKNOWN_FORMAT), read("<?xml version=\"1.0\"?><html><body/></html>"))
    }

    @Test
    fun fileWithoutTracksAndPointsIsEmpty() {
        assertEquals(GeoRead.Failed(GeoError.EMPTY), read("<gpx xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><name>x</name></trk></gpx>"))
    }

    @Test
    fun activityIsMappedFromType() {
        assertEquals(TrackActivity.BIKE, GpxReader.activityOf("Cycling"))
        assertEquals(TrackActivity.BIKE, GpxReader.activityOf("Mountainbike"))
        assertEquals(TrackActivity.WALK, GpxReader.activityOf("walking"))
        assertEquals(null, GpxReader.activityOf(""))
        assertEquals(null, GpxReader.activityOf("kayak"))
    }
}

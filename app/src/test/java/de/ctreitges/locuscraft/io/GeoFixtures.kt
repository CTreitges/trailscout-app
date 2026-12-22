package de.ctreitges.locuscraft.io

import org.junit.Assert.assertTrue
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Selbst geschriebene Testdateien und Hilfen (keine fremden Exporte im Repo). */
object GeoFixtures {
    fun read(text: String): GeoRead = read(text.toByteArray())

    fun read(bytes: ByteArray): GeoRead = GeoFileReader.read { bytes.inputStream() }

    fun ok(text: String): GeoRead.Ok = ok(text.toByteArray())

    fun ok(bytes: ByteArray): GeoRead.Ok {
        val r = read(bytes)
        assertTrue("erwartet lesbar, war $r", r is GeoRead.Ok)
        return r as GeoRead.Ok
    }

    /** ZIP mit den Einträgen in dieser Reihenfolge. */
    fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    fun write(doc: GeoDocument, format: GeoFormat): ByteArray =
        ByteArrayOutputStream().also { GeoWriter.write(doc, format, it) }.toByteArray()

    /**
     * GPX 1.1 wie aus einer fremden Wander-App: Erweiterungen in fremden Namensräumen (Herzfrequenz, Linienstil,
     * App-eigene Felder), Metadaten mit Link, ein Wegpunkt mit Kommentar statt Beschreibung, zwei Abschnitte.
     */
    val FOREIGN_GPX = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" creator="Wanderbuch 3.2" xmlns="http://www.topografix.com/GPX/1/1"
             xmlns:hr="https://example.org/heart/v1" xmlns:app="https://example.org/wanderbuch">
          <metadata>
            <name>Ahrtal &amp; Umgebung</name>
            <link href="https://example.org"><text>Seite</text></link>
            <extensions><app:rating>5</app:rating></extensions>
          </metadata>
          <wpt lat="50.5170000" lon="7.0080000">
            <ele>210.0</ele>
            <name>Brücke</name>
            <cmt>über die Ahr</cmt>
            <sym>Bridge</sym>
            <extensions><app:photo>p1.jpg</app:photo></extensions>
          </wpt>
          <app:unknownTopLevel><wpt lat="1" lon="1"><name>nicht lesen</name></wpt></app:unknownTopLevel>
          <trk>
            <name>Rotweinwanderweg</name>
            <type>hiking</type>
            <extensions><app:color>#ff0000</app:color><app:nested><app:deep>x</app:deep></app:nested></extensions>
            <trkseg>
              <trkpt lat="50.5170000" lon="7.0080000"><ele>210.0</ele><time>2026-05-01T08:00:00Z</time>
                <extensions><hr:hr>98</hr:hr></extensions></trkpt>
              <trkpt lat="50.5180000" lon="7.0090000"><time>2026-05-01T10:00:05+02:00</time></trkpt>
            </trkseg>
            <trkseg>
              <trkpt lat="50.5190000" lon="7.0100000"><time>2026-05-01T08:10:00</time></trkpt>
              <trkpt lat="50.5200000" lon="7.0110000"><time>kaputt</time><ele>abc</ele></trkpt>
            </trkseg>
          </trk>
        </gpx>
    """.trimIndent()

    /** KML wie aus einem Kartenprogramm: Stile, verschachtelte Ordner, MultiGeometry, Polygon, ExtendedData, gx-Erweiterung. */
    val FOREIGN_KML = """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2" xmlns:gx="http://www.google.com/kml/ext/2.2">
        <Document>
          <name>Eifel-Tour</name>
          <Style id="s1"><LineStyle><color>ff0000ff</color><width>4</width></LineStyle></Style>
          <Folder>
            <name>Punkte</name>
            <Placemark>
              <name>Gipfel</name>
              <description><![CDATA[Hohe <b>Acht</b>]]></description>
              <ExtendedData><Data name="x"><value>1</value></Data></ExtendedData>
              <Point><coordinates>7.0123456,50.3876543,747.0</coordinates></Point>
            </Placemark>
            <Folder>
              <name>Tief</name>
              <Placemark><name>See</name><Point><coordinates> 7.1,50.4 </coordinates></Point></Placemark>
            </Folder>
          </Folder>
          <Placemark>
            <name>Runde</name>
            <styleUrl>#s1</styleUrl>
            <gx:balloonVisibility>1</gx:balloonVisibility>
            <MultiGeometry>
              <LineString><tessellate>1</tessellate><coordinates>
                7.0,50.0,300 7.001,50.001,301
                7.002,50.002
              </coordinates></LineString>
              <LineString><coordinates>7.01,50.01 7.011,50.011</coordinates></LineString>
            </MultiGeometry>
          </Placemark>
          <Placemark><name>Fläche</name><Polygon><outerBoundaryIs><LinearRing><coordinates>7,50 7.1,50 7.1,50.1 7,50</coordinates></LinearRing></outerBoundaryIs></Polygon></Placemark>
        </Document>
        </kml>
    """.trimIndent()

    /** Große GPX für den Mengentest (kein Speicher-Trick: echter Text wie aus einer App). */
    fun bigGpx(trackPoints: Int, waypoints: Int): ByteArray {
        val sb = StringBuilder(trackPoints * 90 + waypoints * 90)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Test\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        repeat(waypoints) { i ->
            sb.append("<wpt lat=\"").append(50.0 + i * 0.0001).append("\" lon=\"").append(7.0 + i * 0.0001)
                .append("\"><name>P").append(i).append("</name></wpt>\n")
        }
        sb.append("<trk><name>Lang</name><trkseg>\n")
        repeat(trackPoints) { i ->
            sb.append("<trkpt lat=\"").append(50.0 + i * 0.00001).append("\" lon=\"").append(7.0)
                .append("\"><ele>400.0</ele><time>").append(java.time.Instant.ofEpochSecond(1_780_000_000L + i))
                .append("</time></trkpt>\n")
        }
        sb.append("</trkseg></trk>\n</gpx>\n")
        return sb.toString().toByteArray()
    }
}

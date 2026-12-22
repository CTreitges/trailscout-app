package de.ctreitges.locuscraft.io

import de.ctreitges.locuscraft.map.MapsforgeHeader
import de.ctreitges.locuscraft.map.PmtilesHeader
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * Liest eine fremde GPX-, KML- oder KMZ-Datei ganz in den Speicher (erst danach wird importiert, T8). Das Format wird
 * am Inhalt erkannt, nicht an Name oder MIME-Typ (T7): „PK“ am Anfang = KMZ, sonst XML mit Wurzel `gpx` oder `kml`.
 * Jeder Fehler endet als [GeoRead.Failed], nie als Absturz. Grenzen und Bedrohungen: `threats.md` (T1–T16).
 */
object GeoFileReader {
    /** Nur `content://` (Dateianbieter); `file://` könnte auf eigene private Dateien zeigen (T11). */
    fun isAllowedScheme(scheme: String?): Boolean = scheme == "content"

    private val MAP_MAGIC = PmtilesHeader.MAGIC.toByteArray(Charsets.US_ASCII)
    private val HEAD_SIZE = MapsforgeHeader.MAGIC.length

    /**
     * [open] liefert den Datenstrom (null = nicht lesbar). Laufzeitfehler fremder Anbieter (Zugriff entzogen, Datei weg)
     * werden zu [GeoError.READ_FAILED] (T12).
     */
    fun read(open: () -> InputStream?): GeoRead {
        val input = try {
            open()
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) { // SecurityException, IllegalStateException fremder Anbieter
            null
        } ?: return GeoRead.Failed(GeoError.READ_FAILED)
        return try {
            input.use { readStream(it) }
        } catch (e: GeoReadException) {
            GeoRead.Failed(e.error)
        } catch (e: TooLargeException) {
            GeoRead.Failed(GeoError.TOO_LARGE)
        } catch (e: XmlPullParserException) {
            GeoRead.Failed(GeoError.UNREADABLE)
        } catch (e: ZipException) { // auch Zip-Einträge mit „..“ (Android 14+ lehnt sie ab)
            GeoRead.Failed(GeoError.UNREADABLE)
        } catch (e: IOException) {
            GeoRead.Failed(GeoError.READ_FAILED)
        } catch (e: RuntimeException) { // Anbieter mitten im Lesen oder unerwartete Parser-Fehler: kein Absturz
            GeoRead.Failed(GeoError.READ_FAILED)
        } catch (e: OutOfMemoryError) {
            // Letzte Absicherung (T5): alles Gelesene hängt nur an diesem Aufruf und ist danach frei.
            GeoRead.Failed(GeoError.TOO_LARGE)
        }
    }

    private fun readStream(raw: InputStream): GeoRead.Ok {
        val input = BufferedInputStream(LimitedInputStream(raw, GeoLimits.MAX_BYTES))
        input.mark(HEAD_SIZE)
        val head = input.readNBytes(HEAD_SIZE)
        input.reset()
        // Kartendatei („Teilen“ meldet sie meist als octet-stream): gehört in den Karten-Import, nicht „beschädigt“.
        // Das gilt für PMTiles und für lose OpenAndroMaps-Karten (.map, Mapsforge-Kennung).
        if (head.size >= MAP_MAGIC.size && head.copyOf(MAP_MAGIC.size).contentEquals(MAP_MAGIC)) throw GeoReadException(GeoError.MAP_FILE)
        if (MapsforgeHeader.isMapsforge(head)) throw GeoReadException(GeoError.MAP_FILE)
        val isZip = head.size >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
        val budget = GeoBudget()
        val (document, format) = if (isZip) readKmz(input, budget) to GeoFormat.KMZ else readXml(input, budget)
        if (document.tracks.isEmpty() && document.waypoints.isEmpty()) throw GeoReadException(GeoError.EMPTY)
        return GeoRead.Ok(document, format)
    }

    private fun readXml(input: InputStream, budget: GeoBudget): Pair<GeoDocument, GeoFormat> {
        val p = newParser(input)
        while (p.step() != XmlPullParser.START_TAG) {
            if (p.eventType == XmlPullParser.END_DOCUMENT) throw GeoReadException(GeoError.UNREADABLE)
        }
        return when (p.name) {
            "gpx" -> GpxReader(p, budget).read() to GeoFormat.GPX
            "kml" -> KmlReader(p, budget).read() to GeoFormat.KML
            else -> throw GeoReadException(GeoError.UNKNOWN_FORMAT)
        }
    }

    /**
     * KMZ = ZIP mit einer KML-Datei (meist `doc.kml`). Nichts wird auf die Platte entpackt, Eintragsnamen werden nur
     * verglichen (T4). Alle entpackten Bytes — auch übersprungener Einträge — laufen durch eine Grenze (T3 Zip-Bombe).
     * OpenAndroMaps-ZIPs (Karte `.map` oder Stil `Elevate.xml`) gehören in den Karten-Import ([GeoError.MAP_FILE]):
     * erkannt am ersten solchen Eintrag, ohne ihn zu lesen; Elevate legt `Elevate.xml` hinter seine Symbole in `ele-res/`.
     */
    private fun readKmz(input: InputStream, budget: GeoBudget): GeoDocument {
        val zip = ZipInputStream(input)
        val unzipped = LimitedInputStream(zip, GeoLimits.MAX_BYTES)
        val buffer = ByteArray(BUFFER)
        repeat(GeoLimits.MAX_ZIP_ENTRIES) {
            val entry = zip.nextEntry ?: throw GeoReadException(GeoError.UNKNOWN_FORMAT)
            if (isOpenAndroMapsEntry(entry.name)) throw GeoReadException(GeoError.MAP_FILE)
            if (!entry.isDirectory && entry.name.endsWith(".kml", ignoreCase = true)) {
                val (document, format) = readXml(KeepOpen(unzipped), budget)
                if (format != GeoFormat.KML) throw GeoReadException(GeoError.UNKNOWN_FORMAT)
                return document
            }
            // Eintrag selbst zu Ende lesen, damit ZipInputStream ihn nicht ungezählt überspringt.
            while (unzipped.read(buffer) >= 0) Unit
        }
        throw GeoReadException(GeoError.TOO_LARGE)
    }

    /** Eintrag einer OpenAndroMaps-ZIP: Karte `.map`, Elevate-Stil oder dessen Symbolordner `ele-res/`. */
    fun isOpenAndroMapsEntry(name: String): Boolean =
        name.endsWith(".map", ignoreCase = true) || name.substringAfterLast('/') == OAM_THEME || name.startsWith(OAM_THEME_RES)

    private class KeepOpen(input: InputStream) : FilterInputStream(input) {
        override fun close() = Unit
    }

    private const val BUFFER = 64 * 1024
    private const val OAM_THEME = "Elevate.xml"
    private const val OAM_THEME_RES = "ele-res/"
}

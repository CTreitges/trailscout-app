package de.ctreitges.locuscraft.io

import java.io.OutputStream
import java.io.Writer
import java.time.Instant
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Eigene Schreiber für GPX 1.1 und KML 2.2 (KMZ = ZIP mit `doc.kml`). Texte werden maskiert, in XML 1.0 verbotene
 * Zeichen entfernt (T15). Koordinaten mit 7 Nachkommastellen (≈ 1 cm), Höhe mit 1. Ein KML-Abschnitt braucht
 * mindestens zwei Punkte; kürzere Abschnitte lässt KML weg (GPX behält sie).
 */
object GeoWriter {
    const val CREATOR = "TrailScout"

    fun write(document: GeoDocument, format: GeoFormat, out: OutputStream) {
        when (format) {
            GeoFormat.GPX -> out.bufferedWriter().let { w -> writeGpx(document, w); w.flush() }
            GeoFormat.KML -> out.bufferedWriter().let { w -> writeKml(document, w); w.flush() }
            GeoFormat.KMZ -> {
                val zip = ZipOutputStream(out)
                zip.putNextEntry(ZipEntry("doc.kml"))
                val w = zip.bufferedWriter()
                writeKml(document, w)
                w.flush()
                zip.closeEntry()
                zip.finish()
            }
        }
    }

    fun writeGpx(doc: GeoDocument, w: Writer) {
        w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        w.write("<gpx version=\"1.1\" creator=\"$CREATOR\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        doc.name?.let { w.write("<metadata><name>${xml(it)}</name></metadata>\n") }
        for (p in doc.waypoints) {
            w.write("<wpt lat=\"${coord(p.lat)}\" lon=\"${coord(p.lon)}\">")
            p.altitudeM?.let { w.write("<ele>${alt(it)}</ele>") }
            w.write("<name>${xml(p.name)}</name>")
            if (p.note.isNotEmpty()) w.write("<desc>${xml(p.note)}</desc>")
            // GPX 1.1: link steht nach desc und vor sym. Nur der Dateiname als Verweis, kein Pfad, kein Bild.
            p.photo?.let { w.write("<link href=\"${xml(it)}\"><text>Foto</text><type>image/jpeg</type></link>") }
            p.symbol?.let { w.write("<sym>${xml(it)}</sym>") }
            w.write("</wpt>\n")
        }
        for (t in doc.tracks) {
            w.write("<trk><name>${xml(t.name)}</name>")
            if (t.description.isNotEmpty()) w.write("<desc>${xml(t.description)}</desc>")
            t.activity?.let { w.write("<type>${GpxReader.typeOf(it)}</type>") }
            w.write("\n")
            for (segment in t.segments) {
                w.write("<trkseg>\n")
                for (p in segment) {
                    w.write("<trkpt lat=\"${coord(p.lat)}\" lon=\"${coord(p.lon)}\">")
                    p.altitudeM?.let { w.write("<ele>${alt(it)}</ele>") }
                    p.timeMillis?.let { w.write("<time>${Instant.ofEpochMilli(it)}</time>") }
                    w.write("</trkpt>\n")
                }
                w.write("</trkseg>\n")
            }
            w.write("</trk>\n")
        }
        w.write("</gpx>\n")
    }

    fun writeKml(doc: GeoDocument, w: Writer) {
        w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        w.write("<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document>\n")
        doc.name?.let { w.write("<name>${xml(it)}</name>\n") }
        for (p in doc.waypoints) {
            w.write("<Placemark><name>${xml(p.name)}</name>")
            if (p.note.isNotEmpty()) w.write("<description>${xml(p.note)}</description>")
            w.write("<Point><coordinates>${tuple(p.lon, p.lat, p.altitudeM)}</coordinates></Point></Placemark>\n")
        }
        for (t in doc.tracks) {
            val lines = t.segments.filter { it.size >= 2 }
            if (lines.isEmpty()) continue
            w.write("<Placemark><name>${xml(t.name)}</name>")
            if (t.description.isNotEmpty()) w.write("<description>${xml(t.description)}</description>")
            w.write("<MultiGeometry>\n")
            for (line in lines) {
                w.write("<LineString><coordinates>\n")
                for (p in line) {
                    w.write(tuple(p.lon, p.lat, p.altitudeM))
                    w.write("\n")
                }
                w.write("</coordinates></LineString>\n")
            }
            w.write("</MultiGeometry></Placemark>\n")
        }
        w.write("</Document></kml>\n")
    }

    private fun coord(v: Double) = String.format(Locale.ROOT, "%.7f", v)

    private fun alt(v: Double) = String.format(Locale.ROOT, "%.1f", v)

    private fun tuple(lon: Double, lat: Double, alt: Double?) =
        if (alt == null) "${coord(lon)},${coord(lat)}" else "${coord(lon)},${coord(lat)},${alt(alt)}"

    /** Maskiert `& < > " '` und entfernt Zeichen, die in XML 1.0 verboten sind (Steuerzeichen, einzelne Surrogate). */
    fun xml(s: String): String {
        val sb = StringBuilder(s.length + 16)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '&' -> sb.append("&amp;")
                c == '<' -> sb.append("&lt;")
                c == '>' -> sb.append("&gt;")
                c == '"' -> sb.append("&quot;")
                c == '\'' -> sb.append("&apos;")
                c == '\t' || c == '\n' || c == '\r' -> sb.append(c)
                c < ' ' || c == '￾' || c == '￿' -> Unit
                Character.isHighSurrogate(c) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1]) -> {
                    sb.append(c).append(s[i + 1])
                    i++
                }
                Character.isSurrogate(c) -> Unit
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }
}

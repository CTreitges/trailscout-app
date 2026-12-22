package de.ctreitges.locuscraft.recording

import de.ctreitges.locuscraft.library.TrackPointEntity
import kotlin.math.abs

/** GeoJSON für Linien auf der Karte: ein Linienzug je Abschnitt, Abschnitte mit einem Punkt fallen weg. */
object TrackGeoJson {
    fun multiLine(points: List<TrackPointEntity>): String = feature(points)

    /** Gespeicherte Tracks: ein Feature je Track, alle in einer FeatureCollection. */
    fun collection(tracks: Collection<List<TrackPointEntity>>): String = collectionOf(tracks.map { feature(it) })

    /** FeatureCollection aus fertigen Features ([feature]), in dieser Reihenfolge. */
    fun collectionOf(features: List<String>): String = features.joinToString(
        separator = ",",
        prefix = """{"type":"FeatureCollection","features":[""",
        postfix = "]}",
    )

    /** Ein Track als Feature (MultiLineString). */
    fun feature(points: List<TrackPointEntity>): String {
        val out = StringBuilder(points.size * 26 + 100)
        out.append("""{"type":"Feature","properties":{},"geometry":{"type":"MultiLineString","coordinates":[""")
        var first = true
        for (segment in LiveValues.segments(points)) {
            if (segment.size < 2) continue
            if (!first) out.append(',')
            first = false
            out.append('[')
            segment.forEachIndexed { i, p ->
                if (i > 0) out.append(',')
                appendCoordinate(out, p.lon, p.lat)
            }
            out.append(']')
        }
        return out.append("]}}").toString()
    }

    /** „[lon,lat]“ mit je 7 Nachkommastellen (≈ 1 cm). */
    fun appendCoordinate(out: StringBuilder, lon: Double, lat: Double) {
        out.append('[')
        appendFixed7(out, lon)
        out.append(',')
        appendFixed7(out, lat)
        out.append(']')
    }

    /**
     * Wie `String.format(Locale.ROOT, "%.7f", value)`, aber ohne Formatter: der kostete im Container je Punkt ≈ 0,2 ms,
     * mit 100 000 Trackpunkten ≈ 20 s beim App-Start (Todo 01a23666-ce34). Nur genau auf einer Rundungsgrenze in der
     * 8. Stelle kann die letzte Stelle um 1 abweichen (1 cm, ohne Wirkung auf die Linie).
     */
    fun appendFixed7(out: StringBuilder, value: Double) {
        val scaled = Math.round(abs(value) * SCALE) // halb auf wie der Formatter (kotlin.math.round wäre halb gerade)
        if (value < 0.0 || (value == 0.0 && 1.0 / value < 0.0)) out.append('-') // wie Formatter: auch „-0.0000000“
        out.append(scaled / SCALE.toLong()).append('.')
        val fraction = (scaled % SCALE.toLong()).toString()
        repeat(DECIMALS - fraction.length) { out.append('0') }
        out.append(fraction)
    }

    private const val DECIMALS = 7
    private const val SCALE = 1e7
}

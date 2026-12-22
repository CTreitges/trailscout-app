package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.recording.TrackGeoJson
import java.util.Locale

/** GeoJSON der sichtbaren Punkte: je Punkt ein Feature mit id, name und symbol (für Symbol, Beschriftung, Tippen). */
object PointGeoJson {
    fun collection(points: List<PointEntity>): String = points.joinToString(
        separator = ",",
        prefix = """{"type":"FeatureCollection","features":[""",
        postfix = "]}",
    ) { p ->
        val coordinates = StringBuilder(26).also { TrackGeoJson.appendCoordinate(it, p.lon, p.lat) } // ohne Formatter, schnell
        """{"type":"Feature","properties":{"id":${p.id},"name":${quote(p.name)},"symbol":${quote(PointSymbol.of(p.symbol).name)}},""" +
            """"geometry":{"type":"Point","coordinates":$coordinates}}"""
    }

    /** JSON-Zeichenkette mit Anführungszeichen; Steuerzeichen, „"“ und „\“ maskiert. */
    fun quote(text: String): String = buildString {
        append('"')
        for (c in text) {
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c < ' ' -> append(String.format(Locale.ROOT, "\\u%04x", c.code))
                else -> append(c)
            }
        }
        append('"')
    }
}

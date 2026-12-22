package de.ctreitges.locuscraft.share

import de.ctreitges.locuscraft.coordinates.CoordinateFormat
import de.ctreitges.locuscraft.coordinates.CoordinateStyle
import de.ctreitges.locuscraft.track.GeoPoint
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Letzte Position fürs Teilen: Ort, Genauigkeit in Metern (null = unbekannt) und Zeit der Messung (Epoch-ms). */
data class LocationFix(val point: GeoPoint, val accuracyM: Float?, val timeMillis: Long) {
    companion object {
        /**
         * Die neuere von zwei Messungen. Ist sie gröber als [ROUGH_M] und die andere genauer und höchstens
         * [CLOSE_MS] älter, zählt die andere: Eine Netz-Position verdrängt so kein GPS von eben.
         */
        fun better(a: LocationFix?, b: LocationFix?): LocationFix? {
            if (a == null || b == null) return a ?: b
            val (older, newer) = if (a.timeMillis <= b.timeMillis) a to b else b to a
            val close = newer.timeMillis - older.timeMillis <= CLOSE_MS
            val rough = (newer.accuracyM ?: Float.MAX_VALUE) > ROUGH_M
            val moreExact = (older.accuracyM ?: Float.MAX_VALUE) < (newer.accuracyM ?: Float.MAX_VALUE)
            return if (close && rough && moreExact) older else newer
        }

        private const val CLOSE_MS = 30_000L
        private const val ROUGH_M = 50f
    }
}

/**
 * Text für „Standort teilen“ — reine Kotlin-Logik ohne Android. Der Text funktioniert auch per SMS ohne Datennetz:
 * Koordinaten zum Abschreiben (dezimal und Grad/Minuten), Genauigkeit, Uhrzeit der Messung, OSM-Kartenlink und
 * `geo:`-Link für Karten-Apps. Die Vorlage mit den Wörtern kommt aus den App-Texten (strings.xml).
 *
 * Bedrohungsmodell: Der Standort verlässt das Gerät nur über diesen Weg und nur, wenn der Nutzer „Teilen“ wählt.
 */
object LocationShare {
    private val GERMAN = Locale.GERMANY
    private val TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", GERMAN)

    /** Kartenlink ohne App: openstreetmap.org mit Markierung, Zoom 17 (Wegebene). */
    fun osmLink(p: GeoPoint): String = String.format(
        Locale.ROOT,
        "https://www.openstreetmap.org/?mlat=%.5f&mlon=%.5f#map=17/%.5f/%.5f",
        p.lat, p.lon, p.lat, p.lon,
    )

    /** `geo:`-Link (RFC 5870) mit `?q=` — öffnet auf Android die Karten-App mit Markierung (ohne `q` nur die Gegend). */
    fun geoUri(p: GeoPoint): String = String.format(Locale.ROOT, "geo:%.5f,%.5f?q=%.5f,%.5f", p.lat, p.lon, p.lat, p.lon)

    /** „± 8 m“ bzw. [unknown], wenn das Gerät keine Genauigkeit liefert. */
    fun accuracy(accuracyM: Float?, unknown: String): String =
        accuracyM?.takeIf { it.isFinite() && it >= 0f }?.let { "± ${it.roundToInt()} m" } ?: unknown

    /** „01.12.2026 18:32“ in der Zeitzone des Geräts. */
    fun time(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String = TIME.format(Instant.ofEpochMilli(millis).atZone(zone))

    /** Volle Minuten seit der Messung (nie negativ, falls die Uhr der Messung vorgeht). */
    fun ageMinutes(fix: LocationFix, nowMillis: Long): Long = ((nowMillis - fix.timeMillis) / 60_000).coerceAtLeast(0)

    /**
     * Teilen-Text aus [template] mit den Platzhaltern %1$s Dezimal (immer, für Links), %2$s im gewählten [style] — beim
     * Dezimalformat Grad/Minuten —, %3$s Genauigkeit, %4$s Uhrzeit, %5$s OSM-Link, %6$s `geo:`-Link.
     */
    fun text(
        fix: LocationFix,
        template: String,
        unknownAccuracy: String,
        zone: ZoneId = ZoneId.systemDefault(),
        style: CoordinateStyle = CoordinateStyle.DECIMAL,
    ): String =
        String.format(
            GERMAN,
            template,
            CoordinateFormat.decimal(fix.point),
            CoordinateFormat.line(fix.point, if (style == CoordinateStyle.DECIMAL) CoordinateStyle.DEGREES_MINUTES else style),
            accuracy(fix.accuracyM, unknownAccuracy),
            time(fix.timeMillis, zone),
            osmLink(fix.point),
            geoUri(fix.point),
        )
}

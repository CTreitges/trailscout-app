package de.ctreitges.locuscraft.coordinates

import de.ctreitges.locuscraft.track.GeoPoint
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Koordinaten als Text — reine Kotlin-Logik ohne Android. Zum Abschreiben und Vorlesen deutsch (Komma, O = Ost),
 * für Links und andere Apps maschinenlesbar (Punkt, Minus). 5 Nachkommastellen ≈ 1 m.
 */
object CoordinateFormat {
    private val GERMAN = Locale.GERMANY

    /** Eine Zeile im gewählten [style] (Einstellung „Koordinatenformat“, M3b Teil 3). */
    fun line(p: GeoPoint, style: CoordinateStyle): String = when (style) {
        CoordinateStyle.DECIMAL -> line(p)
        CoordinateStyle.DEGREES_MINUTES -> degreesMinutes(p)
        CoordinateStyle.DEGREES_MINUTES_SECONDS -> degreesMinutesSeconds(p)
    }

    /** Kleine zweite Zeile unter [line]: dezimal, beim Dezimalformat Grad/Minuten — so stehen immer zwei Formate da. */
    fun secondLine(p: GeoPoint, style: CoordinateStyle): String =
        if (style == CoordinateStyle.DECIMAL) degreesMinutes(p) else line(p)

    /** Breite allein im gewählten [style] (große Zeile in „Mein Standort“). */
    fun latitude(p: GeoPoint, style: CoordinateStyle): String = when (style) {
        CoordinateStyle.DECIMAL -> latitude(p)
        CoordinateStyle.DEGREES_MINUTES -> "${if (p.lat < 0) "S" else "N"} ${dm(p.lat)}"
        CoordinateStyle.DEGREES_MINUTES_SECONDS -> "${if (p.lat < 0) "S" else "N"} ${dms(p.lat)}"
    }

    /** Länge allein im gewählten [style]. */
    fun longitude(p: GeoPoint, style: CoordinateStyle): String = when (style) {
        CoordinateStyle.DECIMAL -> longitude(p)
        CoordinateStyle.DEGREES_MINUTES -> "${if (p.lon < 0) "W" else "O"} ${dm(p.lon)}"
        CoordinateStyle.DEGREES_MINUTES_SECONDS -> "${if (p.lon < 0) "W" else "O"} ${dms(p.lon)}"
    }

    /** Grad, Minuten, Sekunden: „N 50° 23' 10,0" O 7° 0' 40,0"“ (Zehntelsekunde ≈ 3 m). */
    fun degreesMinutesSeconds(p: GeoPoint): String =
        "${latitude(p, CoordinateStyle.DEGREES_MINUTES_SECONDS)} ${longitude(p, CoordinateStyle.DEGREES_MINUTES_SECONDS)}"

    /** Sekunden auf Zehntel gerundet; 59,96" wird zur nächsten vollen Minute bzw. zum nächsten Grad statt „60,0"“. */
    private fun dms(value: Double): String {
        val tenths = (abs(value) * 36_000).roundToLong()
        return String.format(GERMAN, "%d° %d' %.1f\"", tenths / 36_000, (tenths % 36_000) / 600, (tenths % 600) / 10.0)
    }

    /** Eine Zeile zum Ablesen: „N 50,38611°   O 7,01111°“ — überall gleich (Punkt, Koordinaten-Leiste, App-Prüfung F12). */
    fun line(p: GeoPoint): String = "${latitude(p)}   ${longitude(p)}"

    /** „50.38611, 7.01111“ — so verstehen es Karten-Apps und Suchfelder. */
    fun decimal(p: GeoPoint): String = String.format(Locale.ROOT, "%.5f, %.5f", p.lat, p.lon)

    /** Breite groß zum Vorlesen: „N 50,38611°“. */
    fun latitude(p: GeoPoint): String = String.format(GERMAN, "%s %.5f°", if (p.lat < 0) "S" else "N", abs(p.lat))

    /** Länge groß zum Vorlesen: „O 7,01111°“. */
    fun longitude(p: GeoPoint): String = String.format(GERMAN, "%s %.5f°", if (p.lon < 0) "W" else "O", abs(p.lon))

    /** Grad und Minuten wie auf Wanderkarten und in Geocaching-Angaben: „N 50° 23,167' O 7° 0,667'“. */
    fun degreesMinutes(p: GeoPoint): String =
        "${latitude(p, CoordinateStyle.DEGREES_MINUTES)} ${longitude(p, CoordinateStyle.DEGREES_MINUTES)}"

    /** Minuten auf Tausendstel gerundet; 59,9996' wird zum nächsten vollen Grad statt „60,000'“. */
    private fun dm(value: Double): String {
        val thousandths = (abs(value) * 60_000).roundToLong()
        return String.format(GERMAN, "%d° %.3f'", thousandths / 60_000, (thousandths % 60_000) / 1000.0)
    }
}

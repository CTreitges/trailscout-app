package de.ctreitges.locuscraft.coordinates

/** Koordinatenformat der Anzeige (Einstellung, M3b Teil 3). Links und Teilen-Links bleiben immer dezimal. */
enum class CoordinateStyle {
    /** „N 50,38611°   O 7,01111°“ — Vorgabe, wie bisher. */
    DECIMAL,

    /** „N 50° 23,167' O 7° 0,667'“ — Wanderkarten, Geocaching. */
    DEGREES_MINUTES,

    /** „N 50° 23' 10,0" O 7° 0' 40,0"“ — ältere Karten, Formulare. */
    DEGREES_MINUTES_SECONDS,
    ;

    companion object {
        /** Gespeicherter Name → Format; Unbekanntes (alte oder kaputte Einstellung) → [DECIMAL]. */
        fun fromName(name: String?): CoordinateStyle = entries.firstOrNull { it.name == name } ?: DECIMAL
    }
}

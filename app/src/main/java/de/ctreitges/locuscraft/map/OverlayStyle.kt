package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.planner.PlanGeoJson

/**
 * Aussehen der eigenen Ebenen, für beide Kartenmotoren dieselbe Quelle (MapLibre-Stil-Ebenen unter `map/maplibre/`,
 * selbst gezeichnete Ebenen unter `map/mapsforge/`). Größen in dp wie MapLibre; Kreisränder liegen außen am Radius
 * (MapLibre `circle-stroke-width`).
 *
 * Ausnahme von „Farben nur aus `ts_` in colors.xml“: Die Farben hier gehören zum Kartenbild wie die Farben der
 * Kartenstile (assets/style, Elevate) und standen schon vor Teil 3 so in den MapLibre-Ebenen; sie sind auf Karten-
 * flächen abgestimmt, nicht auf die Oberfläche. Das Punkt-Symbol nimmt ts_-Farben (PaletteContrastTest „Punkt-Symbol“).
 */
object OverlayStyle {
    /** Gespeicherte Tracks: Violett, etwas schmaler — unterscheidbar von der laufenden Aufzeichnung (Rot-Orange). */
    const val SAVED_TRACK_COLOR = "#7B2FB0"
    const val SAVED_TRACK_WIDTH_DP = 4f

    /** Laufende Aufzeichnung: kräftiges Rot-Orange, hebt sich von Grün (Wald), Blau (Wasser, Standort) und Grau ab. */
    const val RECORDING_COLOR = "#E0451F"
    const val RECORDING_WIDTH_DP = 5f

    /** Geführte Linie (Navigation, Track folgen): Blau wie die geplante Route, breiter als alle anderen Linien. */
    const val NAVIGATION_COLOR = PlanGeoJson.VIA_COLOR
    const val NAVIGATION_WIDTH_DP = 8f

    /** Routenplaner: weißer Rand unter der blauen Linie, Luftlinien gestrichelt (Strich und Lücke je 1,5 × Breite). */
    const val PLAN_CASING_WIDTH_DP = 9f
    const val PLAN_LINE_WIDTH_DP = 6f
    const val OFF_ROAD_WIDTH_DP = 4f
    const val OFF_ROAD_DASH = 1.5f
    const val PLAN_POINT_RADIUS_DP = 14f
    const val PLAN_POINT_SELECTED_RADIUS_DP = 19f
    const val PLAN_POINT_STROKE_DP = 3f
    const val PLAN_POINT_STROKE_COLOR = "#FFFFFF"
    const val PLAN_POINT_SELECTED_STROKE_COLOR = "#FFD600"
    const val PLAN_LABEL_COLOR = "#FFFFFF"

    fun planPointRadiusDp(selected: Boolean) = if (selected) PLAN_POINT_SELECTED_RADIUS_DP else PLAN_POINT_RADIUS_DP

    /**
     * Antippbarer Radius eines Planerpunkts in Bildpunkten wie bei MapLibre (Rechteck ±[hitPx] um die getippte Stelle
     * gegen den Kreis samt Rand): Kreis + Rand + [hitPx].
     */
    fun planPointHitRadiusPx(selected: Boolean, hitPx: Float, density: Float): Double =
        hitPx + (planPointRadiusDp(selected) + PLAN_POINT_STROKE_DP) * density.toDouble()

    /** Beschriftung (Punktname, Planerpunkt): 15 dp, Punktname 1,6 Schrifthöhen unter dem Punkt mit weißem Halo. */
    const val LABEL_SIZE_DP = 15f
    const val POINT_LABEL_OFFSET_EM = 1.6f
    const val POINT_LABEL_COLOR = "#1B1B1B"
    const val LABEL_HALO_COLOR = "#FFFFFF"
    const val LABEL_HALO_WIDTH_DP = 2f

    /** Markierung eingegebener Koordinaten: Zielscheibe (weißer und schwarzer Ring, schwarzer Punkt). */
    const val TARGET_RADIUS_DP = 20f
    const val TARGET_OUTER_WIDTH_DP = 7f
    const val TARGET_INNER_WIDTH_DP = 3f
    const val TARGET_DOT_RADIUS_DP = 4f
    const val TARGET_DOT_STROKE_DP = 1.5f

    /**
     * Standort auf der OpenAndroMaps-Karte (Mapsforge zeichnet ihn selbst): Blau des MapLibre-Standortpunkts (im Foto
     * mf-ml-follow.png gemessen), grau ohne frische Position; weißer Rand, Pfeilspitze in Blick- bzw. Fahrtrichtung.
     */
    const val LOCATION_COLOR = "#4A90E2"
    const val LOCATION_STALE_COLOR = "#8E8E8E"
    const val LOCATION_RIM_COLOR = "#FFFFFF"
    const val LOCATION_DOT_RADIUS_DP = 8f
    const val LOCATION_RIM_WIDTH_DP = 3f
    const val LOCATION_ARROW_LENGTH_DP = 10f

    /** Deckkraft der Fläche des Genauigkeitskreises (0–255); sein Rand ist voll deckend und 1 dp breit. */
    const val LOCATION_ACCURACY_ALPHA = 40
}

package de.ctreitges.locuscraft.map

/**
 * Offline-Kartenstil: `assets/style/light.json`, erzeugt aus @protomaps/basemaps 5.7.2 (Stil CC0, Code BSD-3),
 * Schriften und Symbole aus protomaps/basemaps-assets (OFL bzw. MIT) unter `assets/glyphs` und `assets/sprites`.
 */
object OfflineStyle {
    const val ASSET_PATH = "style/light.json"
    private const val MAP_PLACEHOLDER = "{{PMTILES_URL}}"

    /** Setzt die Kartendatei als Quelle in den Stil ein. */
    fun forMap(styleJson: String, mapFilePath: String): String {
        require(MAP_PLACEHOLDER in styleJson) { "Stil ohne Platzhalter $MAP_PLACEHOLDER" }
        return styleJson.replace(MAP_PLACEHOLDER, "pmtiles://file://$mapFilePath")
    }
}

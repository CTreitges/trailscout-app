package de.ctreitges.locuscraft.map.mapsforge

import org.mapsforge.map.android.graphics.AndroidResourceBitmap

/**
 * Die Symbolbilder aller Kartenstile: Mapsforge hält sie in einer Tabelle je Prozess, die auch die nächste Karte und
 * „Track als Bild“ benutzen. `AndroidGraphicFactory.clearResourceMemoryCache()` leert sie, gibt dabei aber jedes Bild
 * sofort frei (`recycle`). Malte ein Zeichen-Thread es gerade, beendete Android die App („cannot access an
 * invalid/free'd bitmap here!“, Abnahme F23, MapTeardownTest).
 */
// Context7: Mapsforge (/mapsforge/mapsforge, 0.25.0) — mapsforge-map-android-0.25.0-sources.jar: AndroidResourceBitmap
// (RESOURCE_BITMAPS, clearResourceBitmaps), AndroidSvgBitmap; mit KEEP_RESOURCE_BITMAPS gibt sonst niemand sie frei.
internal object LoadedSymbols : AndroidResourceBitmap(0) {
    /** Tabelle leeren, ohne ein Bild freizugeben: Wer noch malt, behält seines; den Rest räumt die Speicherbereinigung ab. */
    fun forget() = synchronized(RESOURCE_BITMAPS) { RESOURCE_BITMAPS.clear() }
}

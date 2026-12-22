package de.ctreitges.locuscraft.map

import java.io.File

/** Welcher Kartenmotor eine Karte zeichnet: MapLibre für PMTiles, Mapsforge für OpenAndroMaps (`.map`). */
enum class MapKind { PMTILES, MAPSFORGE }

/** Was die Kartenansicht zeigt: eine PMTiles-Datei oder alle OpenAndroMaps-Teile zusammen mit ihrem Stil. */
sealed interface MapSource {
    val kind: MapKind

    /** Gebiet der Karte, null = unbekannt. */
    val bounds: MapBounds?

    /** Dateiname der PMTiles-Karte bzw. „OpenAndroMaps“. */
    val name: String

    data class Pmtiles(val file: File, override val bounds: MapBounds?) : MapSource {
        override val kind get() = MapKind.PMTILES
        override val name: String get() = file.name
    }

    /**
     * Alle `.map`-Dateien als eine Karte „OpenAndroMaps“: die Deutschland-Teile wachsen an den
     * Grenzen zusammen. [theme] = Elevate-Stil (Datei `Elevate.xml` im entpackten Ordner), null = eingebauter Stil.
     * [look] = Wandern oder Rad, kräftige Wege, Bergschatten.
     */
    data class OpenAndroMaps(val parts: List<MapInfo>, val theme: File?, val look: MapLook = MapLook()) : MapSource {
        override val kind get() = MapKind.MAPSFORGE
        override val name: String get() = OAM_TITLE
        override val bounds: MapBounds? get() = MapBounds.union(parts.mapNotNull { it.bounds })
        val files: List<File> get() = parts.map { it.file }
    }

    companion object {
        /** Anzeigename der zusammengesetzten Karte. */
        const val OAM_TITLE = "OpenAndroMaps"

        /** Downloadseite (nie eine Datei- oder Spiegel-URL: OpenAndroMaps verbietet Direktlinks). */
        const val OAM_PAGE = "https://www.openandromaps.org/downloads/deutschland"
    }
}

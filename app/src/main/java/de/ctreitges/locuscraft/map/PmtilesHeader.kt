package de.ctreitges.locuscraft.map

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Rechteck in Grad (WGS84), das eine Kartendatei abdeckt. */
data class MapBounds(val west: Double, val south: Double, val east: Double, val north: Double) {
    val centerLat: Double get() = (south + north) / 2

    /** Breite in Längengraden; liegt Ost westlich von West, überquert die Karte die Datumsgrenze. */
    val lonSpan: Double get() = if (east < west) east - west + 360 else east - west

    val centerLon: Double get() {
        val center = west + lonSpan / 2
        return if (center > 180) center - 360 else center
    }

    companion object {
        /**
         * Kleinstes Rechteck um alle [parts] (OpenAndroMaps-Teile einer Karte); null ohne Teile. Teile über die
         * Datumsgrenze kommen bei OpenAndroMaps nicht vor und werden nicht gesondert behandelt.
         */
        fun union(parts: List<MapBounds>): MapBounds? = if (parts.isEmpty()) null else MapBounds(
            west = parts.minOf { it.west },
            south = parts.minOf { it.south },
            east = parts.maxOf { it.east },
            north = parts.maxOf { it.north },
        )
    }
}

/** Was die App aus dem Kopf einer Kartendatei braucht: Gebiet und Kachelart. */
data class PmtilesInfo(val bounds: MapBounds, val tileType: Int) {
    /** Der Offline-Stil zeichnet nur Vektorkacheln (MVT); Rasterkarten (Bilder) bleiben damit leer. */
    val isVector: Boolean get() = tileType == PmtilesHeader.TILE_TYPE_MVT

    /** Bildkacheln: PNG, JPEG, WebP oder AVIF. */
    val isRaster: Boolean get() = tileType in 2..5
}

/**
 * Liest den festen Kopf einer PMTiles-Datei (Version 3, 127 Byte, Little Endian).
 * Spezifikation: github.com/protomaps/PMTiles, spec/v3 — Kachelart als Byte 99 (1 = MVT, 2 = PNG, 3 = JPEG, 4 = WebP,
 * 5 = AVIF), Grenzen als int32 in 1e-7 Grad ab Byte 102.
 */
object PmtilesHeader {
    const val SIZE = 127
    const val TILE_TYPE_MVT = 1
    const val MAGIC = "PMTiles"
    private const val VERSION = 3
    private const val TILE_TYPE_OFFSET = 99
    private const val BOUNDS_OFFSET = 102
    private const val SECTIONS_OFFSET = 8
    private const val SECTIONS = 4

    /** Gebiet und Kachelart, oder null, wenn die Bytes kein PMTiles-v3-Kopf sind. */
    fun read(header: ByteArray): PmtilesInfo? {
        if (header.size < SIZE) return null
        if (String(header, 0, MAGIC.length, Charsets.US_ASCII) != MAGIC) return null
        if (header[MAGIC.length].toInt() != VERSION) return null
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        fun degrees(index: Int) = buf.getInt(BOUNDS_OFFSET + 4 * index) / 1e7
        val bounds = MapBounds(west = degrees(0), south = degrees(1), east = degrees(2), north = degrees(3))
        return PmtilesInfo(bounds, tileType = header[TILE_TYPE_OFFSET].toInt())
    }

    /**
     * Größe der ganzen Datei laut Kopf: das Ende des hintersten der vier Abschnitte (Wurzelverzeichnis, Metadaten,
     * Blattverzeichnisse, Kacheldaten; je Offset und Länge als uint64 ab Byte 8). null, wenn die Bytes kein Kopf sind
     * oder eine Angabe nicht plausibel ist (als int64 negativ, Summe läuft über).
     */
    fun declaredBytes(header: ByteArray): Long? {
        if (read(header) == null) return null
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        var end = SIZE.toLong()
        for (section in 0 until SECTIONS) {
            val offset = buf.getLong(SECTIONS_OFFSET + 16 * section)
            val length = buf.getLong(SECTIONS_OFFSET + 16 * section + 8)
            if (offset < 0 || length < 0 || offset > Long.MAX_VALUE - length) return null
            end = maxOf(end, offset + length)
        }
        return end
    }

    /** Grenzen der Karte, oder null, wenn die Bytes kein PMTiles-v3-Kopf sind. */
    fun readBounds(header: ByteArray): MapBounds? = read(header)?.bounds
}

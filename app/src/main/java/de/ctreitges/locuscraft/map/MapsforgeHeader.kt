package de.ctreitges.locuscraft.map

import java.nio.ByteBuffer

/**
 * Liest den Anfang einer Mapsforge-Kartendatei (`.map`, Big Endian): Kennung „mapsforge binary OSM“, dann Kopfgröße,
 * Version, Dateigröße, Erstellzeit und ab Byte 44 das Gebiet als vier int32 in Mikrograd (minLat, minLon, maxLat,
 * maxLon). Spezifikation: github.com/mapsforge/mapsforge, docs/Specification-Binary-Map-File.md. Ohne
 * Mapsforge-Bibliothek, damit Import und Kartenliste sie nicht laden.
 */
object MapsforgeHeader {
    const val MAGIC = "mapsforge binary OSM"
    const val SIZE = 60
    private const val BOUNDS_OFFSET = 44
    private const val MICRO = 1e6

    /** true, wenn [head] mit der Mapsforge-Kennung beginnt. */
    fun isMapsforge(head: ByteArray): Boolean {
        val magic = MAGIC.toByteArray(Charsets.US_ASCII)
        return head.size >= magic.size && head.copyOf(magic.size).contentEquals(magic)
    }

    /** Gebiet aus den ersten [SIZE] Bytes; null, wenn es keine Mapsforge-Datei ist oder die Werte unmöglich sind. */
    fun readBounds(head: ByteArray): MapBounds? {
        if (head.size < SIZE || !isMapsforge(head)) return null
        val buf = ByteBuffer.wrap(head, BOUNDS_OFFSET, 16) // Big Endian ist Standard
        val south = buf.int / MICRO
        val west = buf.int / MICRO
        val north = buf.int / MICRO
        val east = buf.int / MICRO
        val valid = south in -90.0..90.0 && north in -90.0..90.0 && south < north &&
            west in -180.0..180.0 && east in -180.0..180.0 && west < east
        return if (valid) MapBounds(west, south, east, north) else null
    }
}

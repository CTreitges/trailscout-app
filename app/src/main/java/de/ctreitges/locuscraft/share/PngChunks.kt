package de.ctreitges.locuscraft.share

import java.io.ByteArrayOutputStream

/**
 * PNG-Metadaten entfernen (Bedrohungsmodell Teilen als Bild): nur Bild-Chunks bleiben (Whitelist), also kein eXIf
 * (Kamera-Ort), tEXt/zTXt/iTXt (freie Texte) oder tIME. Androids Encoder schreibt heute keine davon; die Whitelist
 * sichert das auch für spätere Encoder ab. Aufbau laut PNG-Spezifikation: 8 Byte Signatur, dann je Chunk
 * Länge (4, big-endian), Typ (4), Daten, CRC (4).
 */
object PngChunks {
    private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /** Bild-Chunks, die bleiben dürfen; alles andere fällt weg. */
    val KEEP = setOf("IHDR", "PLTE", "IDAT", "IEND", "tRNS", "sRGB", "gAMA", "cHRM", "iCCP", "sBIT", "pHYs")

    /** Typen der Chunks in Reihenfolge; wirft bei kaputter Datei. */
    fun types(png: ByteArray): List<String> = chunks(png).map { it.type }

    /** Dieselbe PNG nur mit [KEEP]-Chunks. */
    fun withoutMetadata(png: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(png.size)
        out.write(SIGNATURE)
        chunks(png).filter { it.type in KEEP }.forEach { out.write(png, it.start, it.end - it.start) }
        return out.toByteArray()
    }

    private class Chunk(val type: String, val start: Int, val end: Int)

    private fun chunks(png: ByteArray): List<Chunk> {
        require(png.size >= SIGNATURE.size && SIGNATURE.indices.all { png[it] == SIGNATURE[it] }) { "keine PNG-Datei" }
        val result = mutableListOf<Chunk>()
        var pos = SIGNATURE.size
        while (pos < png.size) {
            require(pos + 8 <= png.size) { "PNG abgeschnitten" }
            val length = (0 until 4).fold(0L) { acc, i -> (acc shl 8) or (png[pos + i].toLong() and 0xFF) }
            val end = pos + 12 + length
            require(end <= png.size) { "PNG abgeschnitten" }
            val type = String(png, pos + 4, 4, Charsets.US_ASCII)
            result += Chunk(type, pos, end.toInt())
            pos = end.toInt()
            if (type == "IEND") break
        }
        return result
    }
}

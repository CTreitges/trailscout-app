package de.ctreitges.locuscraft.map

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Kleine Mapsforge-Dateien und ZIPs für Tests: Kopf wie bei OpenAndroMaps (Germany-Mid: 49,0–51,77° N, 5,58–15,2° O). */
object MapsforgeFixture {
    val GERMANY_MID = MapBounds(west = 5.58, south = 49.0, east = 15.2, north = 51.77)

    /** Gültiger Kopf (Kennung, Kopfgröße, Version 5, Dateigröße, Zeit, Gebiet in Mikrograd), dahinter [bodyBytes] Bytes. */
    fun file(bounds: MapBounds = GERMANY_MID, bodyBytes: Int = 100): ByteArray {
        val head = ByteBuffer.allocate(MapsforgeHeader.SIZE)
        head.put(MapsforgeHeader.MAGIC.toByteArray(Charsets.US_ASCII))
        head.putInt(24_938)
        head.putInt(5)
        head.putLong((MapsforgeHeader.SIZE + bodyBytes).toLong())
        head.putLong(1_796_151_670_969)
        head.putInt(Math.round(bounds.south * 1e6).toInt())
        head.putInt(Math.round(bounds.west * 1e6).toInt())
        head.putInt(Math.round(bounds.north * 1e6).toInt())
        head.putInt(Math.round(bounds.east * 1e6).toInt())
        return head.array() + ByteArray(bodyBytes) { (it % 251).toByte() }
    }

    /** ZIP mit diesen Einträgen (Deflate, Größen erst im Datendeskriptor — wie ZipOutputStream schreibt). */
    fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /**
     * Ein Eintrag mit Größe im lokalen Kopf wie bei OpenAndroMaps, aber [declaredSize] gelogen: entpackt sind es
     * [content].size Bytes (Größenbombe). Nur der lokale Kopf, ZipInputStream braucht kein Verzeichnis am Ende.
     */
    fun zipWithDeclaredSize(name: String, content: ByteArray, declaredSize: Int): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(content)
        deflater.finish()
        val compressed = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (!deflater.finished()) compressed.write(buf, 0, deflater.deflate(buf))
        val data = compressed.toByteArray()
        val crc = CRC32().apply { update(content) }.value
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        val header = ByteBuffer.allocate(30).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(0x04034b50).putShort(20).putShort(0).putShort(8).putShort(0).putShort(0)
            .putInt(crc.toInt()).putInt(data.size).putInt(declaredSize).putShort(nameBytes.size.toShort()).putShort(0)
        return header.array() + nameBytes + data
    }
}

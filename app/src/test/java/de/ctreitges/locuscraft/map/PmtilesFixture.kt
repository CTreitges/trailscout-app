package de.ctreitges.locuscraft.map

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Selbst gebaute Kartendatei-Köpfe für Tests (kein echtes Kartenmaterial). */
object PmtilesFixture {
    // Erste 127 Byte der echten Eifel-Datei (pmtiles extract --bbox=5.85,49.85,7.45,50.85, Protomaps-Build 20261129)
    val eifelHeader: ByteArray = (
        "504d54696c6573037f000000000000004200000000000000c1000000000000009c040000000000005d050000" +
            "00000000ede70000000000004aed0000000000000cadf20e00000000246f000000000000246f000000000000" +
            "246f00000000000001020201000fa0a37c03a081b61da0c7700420184f1e00a0b5f603e0cc021e"
        ).chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** Kopf mit anderer Kachelart (Byte 99), z. B. 2 = PNG. */
    fun withTileType(type: Int): ByteArray = eifelHeader.copyOf().also { it[99] = type.toByte() }

    /** Kopf mit anderen Grenzen in Grad. */
    fun withBounds(west: Double, south: Double, east: Double, north: Double): ByteArray =
        eifelHeader.copyOf().also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(102, (west * 1e7).toInt()).putInt(106, (south * 1e7).toInt())
                .putInt(110, (east * 1e7).toInt()).putInt(114, (north * 1e7).toInt())
        }

    /** Kopf, dessen Kacheldaten [bytes] lang sind (Byte 64, uint64): damit ist die Datei laut Kopf 60 746 + [bytes] Byte groß. */
    fun withTileDataLength(bytes: Long): ByteArray =
        eifelHeader.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(64, bytes) }

    /** Ganze „Datei“: Kopf plus [bodyBytes] Füllbytes mit dem Wert [fill] (unterscheidbare Inhalte). */
    fun file(header: ByteArray = eifelHeader, bodyBytes: Int = 64 * 1024, fill: Int = 0): ByteArray =
        header + ByteArray(bodyBytes) { fill.toByte() }
}

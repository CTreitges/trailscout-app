package de.ctreitges.locuscraft.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Bedrohungsmodell Bild-Teilen: keine Ortsdaten (eXIf) und keine Texte in der geteilten PNG. */
class PngChunksTest {
    private val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    private fun chunk(type: String, data: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        val n = data.size
        write(byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()))
        write(type.toByteArray(Charsets.US_ASCII))
        write(data)
        write(ByteArray(4)) // CRC wird nicht geprüft, nur mitkopiert
    }.toByteArray()

    private fun png(vararg chunks: ByteArray) = signature + chunks.reduce { a, b -> a + b }

    @Test
    fun stripsExifAndTextButKeepsImage() {
        val ihdr = chunk("IHDR", ByteArray(13) { it.toByte() })
        val idat = chunk("IDAT", byteArrayOf(1, 2, 3, 4, 5))
        val iend = chunk("IEND", ByteArray(0))
        val input = png(
            ihdr,
            chunk("eXIf", "GPS 50.3 6.9".toByteArray()),
            chunk("tEXt", "Comment\u0000Eifel".toByteArray()),
            chunk("iTXt", ByteArray(3)),
            chunk("tIME", ByteArray(7)),
            idat,
            iend,
        )
        assertEquals(listOf("IHDR", "eXIf", "tEXt", "iTXt", "tIME", "IDAT", "IEND"), PngChunks.types(input))
        val out = PngChunks.withoutMetadata(input)
        assertEquals(listOf("IHDR", "IDAT", "IEND"), PngChunks.types(out))
        // Bild-Chunks bleiben Byte für Byte gleich.
        assertEquals((signature + ihdr + idat + iend).toList(), out.toList())
    }

    @Test
    fun cleanPngStaysUnchanged() {
        val input = png(chunk("IHDR", ByteArray(13)), chunk("sRGB", byteArrayOf(0)), chunk("IDAT", ByteArray(9)), chunk("IEND", ByteArray(0)))
        assertEquals(input.toList(), PngChunks.withoutMetadata(input).toList())
    }

    @Test
    fun rejectsOtherFilesAndTruncatedPng() {
        assertThrows(IllegalArgumentException::class.java) { PngChunks.types("GIF89a".toByteArray()) }
        val cut = png(chunk("IHDR", ByteArray(13))).copyOf(20)
        assertThrows(IllegalArgumentException::class.java) { PngChunks.withoutMetadata(cut) }
    }
}

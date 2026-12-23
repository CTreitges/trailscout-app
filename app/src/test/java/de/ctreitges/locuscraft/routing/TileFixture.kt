package de.ctreitges.locuscraft.routing

import btools.util.Crc32
import java.nio.ByteBuffer

/** Kleine nachgebaute Routing-Kacheln im Format von BRouter 1.7.10; die echte Engine liest sie. */
object TileFixture {
    private const val FIELDS = 25
    private const val INDEX = 32 * 32 * 4
    private const val HEAD = 8 * FIELDS

    /** Heil, aber ohne einen einzigen Weg: alle 25 Felder zu 1° × 1° sind leer, Kopf und Verzeichnisse stimmen. */
    fun healthy(version: Int = 11): ByteArray {
        val head = ByteBuffer.allocate(HEAD)
        repeat(FIELDS) { head.putLong((version.toLong() shl 48) or (HEAD + (it + 1L) * INDEX)) }
        val index = ByteBuffer.allocate(INDEX)
        repeat(INDEX / 4) { index.putInt(INDEX) }
        val tail = ByteBuffer.allocate(8 + 4 + FIELDS * 4).putLong(0).putInt(Crc32.crc(head.array(), 0, HEAD) xor 2)
        repeat(FIELDS) { tail.putInt(Crc32.crc(index.array(), 0, INDEX)) }
        return ByteArray(HEAD + FIELDS * INDEX).also { all ->
            head.array().copyInto(all)
            repeat(FIELDS) { index.array().copyInto(all, HEAD + it * INDEX) }
        } + tail.array()
    }

    /** Schäden, zu denen die Engine kein Gebiet nennt. */
    val unnamed: Map<String, ByteArray> = mapOf(
        "zu kurz" to healthy().run { copyOf(size / 2) },
        "Kopf" to healthy().apply { this[100]++ },
        "Verzeichnis" to healthy().apply { repeat(FIELDS) { this[HEAD + it * INDEX + 100]++ } },
    )

    /** Schon der Anfang ist Unsinn; hier nennt die Engine das Gebiet. */
    val garbage = ByteArray(200_000) { (it * 31 + 7).toByte() }
}

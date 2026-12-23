package de.ctreitges.locuscraft.routing

import btools.util.Crc32
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/** Kleine nachgebaute Routing-Kacheln im Format von BRouter 1.7.10; die echte Engine liest sie. */
object TileFixture {
    private const val FIELDS = 25
    private const val CELLS = 32 * 32
    private const val INDEX = CELLS * 4
    private const val HEAD = 8 * FIELDS

    /** Der Schaden in [unnamed], mit dem sich die Datei noch öffnen lässt. */
    const val INSIDE = "Inhalt"

    /** Heil, aber ohne einen einzigen Weg: alle 25 Felder zu 1° × 1° sind leer, Kopf und Verzeichnisse stimmen. */
    fun healthy(version: Int = 11): ByteArray = tile(version, 0, 0) { false }

    /** Alle Felder haben Inhalt; [damaged] sagt je Stück (0 bis 25.599), ob seine Prüfsumme falsch ist. */
    fun withContent(damaged: (Int) -> Boolean): ByteArray = tile(11, FIELDS, 100, damaged)

    /** Heil und zum Lesen 2 GB groß, auf der Platte nur 4 MB: Die ganze Datei zu prüfen dauert mehrere Sekunden. */
    fun saveHuge(file: File) = RandomAccessFile(file, "rw").use { write(it, 11, 1, 2_000_000) { false } }

    private fun tile(version: Int, filled: Int, cellBytes: Int, damaged: (Int) -> Boolean): ByteArray {
        val file = File.createTempFile("tile", ".rd5")
        try {
            RandomAccessFile(file, "rw").use { write(it, version, filled, cellBytes, damaged) }
            return file.readBytes()
        } finally {
            file.delete()
        }
    }

    /** Die ersten [filled] Felder haben je [CELLS] Stücke zu [cellBytes] Byte: Nullen, am Ende die Prüfsumme. */
    private fun write(file: RandomAccessFile, version: Int, filled: Int, cellBytes: Int, damaged: (Int) -> Boolean) {
        val head = ByteBuffer.allocate(HEAD)
        val tail = ByteBuffer.allocate(8 + 4 + FIELDS * 4)
        val checksum = Crc32.crc(ByteArray(cellBytes), 0, maxOf(0, cellBytes - 4)) xor 2
        val fields = (0 until FIELDS).map { field -> IntArray(CELLS) { INDEX + if (field < filled) (it + 1) * cellBytes else 0 } }
        val starts = fields.runningFold(HEAD.toLong()) { start, ends -> start + ends.last() }
        starts.drop(1).forEach { head.putLong((version.toLong() shl 48) or it) }
        tail.putLong(0).putInt(Crc32.crc(head.array(), 0, HEAD) xor 2)
        file.write(head.array())
        fields.forEachIndexed { field, ends ->
            val index = ByteBuffer.allocate(INDEX).apply { ends.forEach { putInt(it) } }.array()
            tail.putInt(Crc32.crc(index, 0, INDEX))
            file.seek(starts[field])
            file.write(index)
            if (field < filled) ends.forEachIndexed { cell, end ->
                file.seek(starts[field] + end - 4)
                file.writeInt(if (damaged(field * CELLS + cell)) checksum + 1 else checksum)
            }
        }
        file.seek(starts.last())
        file.write(tail.array())
    }

    /** Schäden, zu denen die Engine kein Gebiet nennt. */
    val unnamed: Map<String, ByteArray> = mapOf(
        "zu kurz" to healthy().run { copyOf(size / 2) },
        "Kopf" to healthy().apply { this[100]++ },
        "Verzeichnis" to healthy().apply { repeat(FIELDS) { this[HEAD + it * INDEX + 100]++ } },
        INSIDE to withContent { true },
    )

    /** Schon der Anfang ist Unsinn; hier nennt die Engine das Gebiet. */
    val garbage = ByteArray(200_000) { (it * 31 + 7).toByte() }
}

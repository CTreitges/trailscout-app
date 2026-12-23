package de.ctreitges.locuscraft.routing

import btools.util.Crc32
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.Planner
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer

/**
 * Beschädigter Inhalt, leere und winzige Dateien: Die echte Engine (BRouter 1.7.10) meldet sie als „checkum error“ oder
 * gar nicht. Der Planer soll trotzdem „neu laden“ anbieten statt „Fehler“ oder „kein Weg“ (Prüfung P2-BROKENAREA).
 */
class BrokenTileContentTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val points = listOf(GeoPoint(49.95, 6.95), GeoPoint(49.96, 6.96))

    /** Was der Planer zeigt, wenn `E5_N45.rd5` aus [bytes] besteht. */
    private fun shown(bytes: ByteArray): PlanState? {
        File(dir.root, "E5_N45.rd5").writeBytes(bytes)
        val result = BRouterEngine(dir.root, File("src/main/assets/brouter/profiles2")).route(points, RoutingProfile.HIKING)
        return Planner.stateOf(result, RoutePlan(points))
    }

    private val loadAgain = PlanState.NeedTiles(listOf("E5_N45"), broken = true)

    @Test
    fun damagedContentOffersToLoadAgain() = assertEquals(loadAgain, shown(tileWithDamagedContent()))

    /** Prüfsumme stimmt, der Inhalt ist trotzdem nicht lesbar: „old, unsupported data-format“. */
    @Test
    fun contentInAnOldFormatOffersToLoadAgain() =
        assertEquals(loadAgain, shown(tileWithDamagedContent(checksum = Crc32.crc(ByteArray(BLOCK), 0, BLOCK - 4))))

    @Test
    fun emptyOrTinyFileOffersToLoadAgain() {
        assertEquals("leer", loadAgain, shown(ByteArray(0)))
        assertEquals("100 Byte", loadAgain, shown(tileWithDamagedContent().copyOf(100)))
        assertEquals("ein Byte zu kurz für den Kopf", loadAgain, shown(tileWithDamagedContent().copyOf(199)))
    }

    private companion object {
        const val FIELD = 9 // 6–7° O, 49–50° N in E5_N45
        const val CELLS = 32 * 32
        const val BLOCK = 60

        /**
         * Kachel mit einem einzigen 1°-Feld; Kopf und Verzeichnis stimmen samt Prüfsummen, der Inhalt (nur Nullen) nicht.
         * [checksum] steht am Ende jedes Blocks.
         */
        fun tileWithDamagedContent(checksum: Int = 0): ByteArray {
            val index = ByteBuffer.allocate(CELLS * 4)
            repeat(CELLS) { index.putInt(CELLS * 4 + (it + 1) * BLOCK) }
            val blocks = ByteBuffer.allocate(CELLS * BLOCK)
            repeat(CELLS) { blocks.putInt((it + 1) * BLOCK - 4, checksum) }
            val body = index.array() + blocks.array()
            val head = ByteBuffer.allocate(200)
            repeat(25) { head.putLong((11L shl 48) or (if (it < FIELD) 200L else 200L + body.size)) }
            val tail = ByteBuffer.allocate(8 + 26 * 4).putLong(0).putInt(Crc32.crc(head.array(), 0, 200) xor 2)
            repeat(25) { tail.putInt(Crc32.crc(index.array(), 0, index.capacity())) }
            return head.array() + body + tail.array()
        }
    }
}

package de.ctreitges.locuscraft.routing

import de.ctreitges.locuscraft.planner.RoundDirection
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.planner.RoundTrip
import de.ctreitges.locuscraft.planner.RoundWish
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

/**
 * Was die echte Engine (BRouter 1.7.10) zu kaputten Kacheln sagt und wann sie das Gebiet nennt. Die kaputte Kachel ist
 * klein und nachgebaut; die heile E5_N50 nebenan ist echt (wie `BRouterEngineTest`; in CI nie übersprungen).
 */
class BrokenTileMessagesTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val engine by lazy { BRouterEngine(dir.root, File("src/main/assets/brouter/profiles2")) }

    private fun save(bytes: ByteArray) = File(dir.root, "E5_N45.rd5").writeBytes(bytes)

    private fun messageFor(bytes: ByteArray): String {
        save(bytes)
        val result = engine.route(listOf(GeoPoint(49.95, 6.95), GeoPoint(49.96, 6.96)), RoutingProfile.HIKING)
        assertTrue("Ergebnis: $result", result is RouteResult.BrokenTiles)
        return (result as RouteResult.BrokenTiles).detail
    }

    @Test
    fun aWrongVersionOrAnUnreadableStartNamesTheArea() {
        assertEquals("E5_N45", TileName.fromBrokenMessage(messageFor(TileFixture.healthy(version = 10))))
        assertEquals("E5_N45", TileName.fromBrokenMessage(messageFor(TileFixture.garbage)))
    }

    @Test
    fun aShortFileOrAWrongChecksumNamesNoArea() {
        val messages = TileFixture.unnamed.values.map(::messageFor)
        val expected = listOf("file of size 51356 too short, should be 102712", "top index checksum error", "sub index checksum error", "checkum error")
        assertEquals(expected, messages)
        messages.forEach { assertEquals(it, null, TileName.fromBrokenMessage(it)) }
    }

    /** Heile Kachel nördlich von 50,0° N, kaputte südlich davon. */
    private fun realNorthBrokenSouth() {
        val real = System.getenv("LC_SEGMENT_DIR")?.let { File(it, "E5_N50.rd5") }
        val present = real?.isFile == true
        if (System.getenv("CI") != null) assertTrue("CI: Kachel fehlt: $real", present) else assumeTrue("lokal ohne Kachel E5_N50.rd5", present)
        Files.createSymbolicLink(File(dir.root, "E5_N50.rd5").toPath(), real!!.absoluteFile.toPath())
        save(TileFixture.garbage)
    }

    private fun namedBy(result: RouteResult) = TileName.fromBrokenMessage((result as RouteResult.BrokenTiles).detail)

    @Test
    fun realRouteWithADetourNamesTheAreaBeyondTheBorder() {
        realNorthBrokenSouth()
        val points = listOf(GeoPoint(50.004, 6.95), GeoPoint(50.004, 7.0))
        assertEquals("die Luftlinie bleibt im Norden", listOf("E5_N50"), TileName.tilesFor(points))
        assertEquals("E5_N45", namedBy(engine.route(points, RoutingProfile.HIKING)))
    }

    @Test
    fun realRoundTripFromTheBorderNamesTheNeighbour() {
        realNorthBrokenSouth()
        val wish = RoundWish(GeoPoint(50.01, 6.95), RoutingProfile.HIKING, 10_000, RoundDirection.SOUTH)
        val result = RoundTrip(engine).find(wish, loaded = setOf("E5_N50", "E5_N45"))
        assertTrue("Ergebnis: $result", result is RoundResult.Failed)
        assertEquals("E5_N45", namedBy((result as RoundResult.Failed).result))
    }
}

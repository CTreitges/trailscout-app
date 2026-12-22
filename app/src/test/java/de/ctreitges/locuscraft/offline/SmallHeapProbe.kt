package de.ctreitges.locuscraft.offline

import de.ctreitges.locuscraft.offline.PlaceMapFixture.Poi
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.mapsforge.core.model.Tile
import org.mapsforge.map.reader.MapFile
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Liest eine Karte in einer eigenen Java-Maschine mit wenig Speicher. So läuft der echte Leser wirklich in einen
 * `OutOfMemoryError`, ohne die übrigen Tests zu stören.
 */
object SmallHeapProbe {
    private const val HEAP = "-Xmx40m"

    /** Eine gültige Karte mit so vielen Punkten in einem Block, dass sie nicht in [HEAP] passen. */
    fun crowdedMap(file: File): File {
        val poi = Poi("natural=tree", null, 50.36, 6.95)
        return PlaceMapFixture.write(file, List(600_000) { poi })
    }

    /** Startet [main] mit [mode] und gibt dessen Ausgabe zurück. */
    fun run(mode: String, map: File, dir: File): String {
        val classes = listOf(SmallHeapProbe::class.java, PlaceIndex::class.java, MapFile::class.java, Tile::class.java, Unit::class.java)
        val path = (classes.map { File(it.protectionDomain.codeSource.location.toURI()).path } + System.getProperty("java.class.path"))
            .distinct().joinToString(File.pathSeparator)
        val java = File(System.getProperty("java.home"), "bin/java").path
        val out = File(dir, "probe-$mode.txt")
        val process = ProcessBuilder(java, HEAP, "-cp", path, SmallHeapProbe::class.java.name, mode, map.path, dir.path)
            .redirectErrorStream(true).redirectOutput(out).start()
        if (!process.waitFor(60, TimeUnit.SECONDS)) process.destroyForcibly()
        assertEquals(out.readText().take(2_000), 0, process.waitFor())
        return out.readText().trim()
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val map = File(args[1])
        when (args[0]) {
            "index" -> println("unreadable=${PlaceIndex(File(args[2], "small-heap")).load(listOf(map)).unreadable.map { it.name }}")
            "nearby" -> println("unreadable=${NearbyReader().read(listOf(map), GeoPoint(50.36, 6.95), 2_000.0, NearbyKind.entries.toSet()).unreadable.map { it.name }}")
        }
    }
}

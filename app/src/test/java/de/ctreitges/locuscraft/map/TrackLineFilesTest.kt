package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.library.TrackFingerprint
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.recording.TrackGeoJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Todo 01a23666-ce34: fertige Linien als Datei, damit der App-Start keine Trackpunkte liest. */
class TrackLineFilesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun track(id: Long, n: Int) =
        (0 until n).map { TrackPointEntity(id = id * 100 + it, trackId = id, lat = 50.0 + it * 1e-4, lon = 7.0, timeMillis = 0, altitudeM = null) }

    private val tracks = mapOf(1L to track(1, 3), 2L to track(2, 5))
    private val prints = listOf(TrackFingerprint(1, 3, 102), TrackFingerprint(2, 5, 204))

    /** Wie MapOverlays.sync: Dateien laden, Fehlendes lesen; liefert Karte und Zahl gelesener Punkte. */
    private fun TrackFeatureCache.show(ids: List<Long>, current: List<TrackFingerprint> = prints): Pair<String, Int> {
        loadFiles(ids, current)
        val read = missing(ids).flatMap { tracks.getValue(it) }
        return collection(ids, read) to read.size
    }

    private val expected = TrackGeoJson.collection(listOf(track(1, 3), track(2, 5)))

    @Test
    fun secondStartReadsNoPointsAndShowsTheSameMap() {
        val dir = tmp.newFolder("lines")
        assertEquals(expected to 8, TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L)))
        // neuer Prozess: neuer Cache, gleiche Dateien
        assertEquals(expected to 0, TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L)))
    }

    @Test
    fun changedPointsAreReadAgain() {
        val dir = tmp.newFolder("lines")
        TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L))
        // z. B. Sicherung eingespielt: Track 2 hat jetzt andere Punkte (andere letzte Id)
        val changed = listOf(prints[0], TrackFingerprint(2, 5, 999))
        assertEquals(5, TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L), changed).second)
        assertEquals("alte Datei von Track 2 weg", listOf("1-3-102.json", "2-5-999.json"), dir.list()!!.sorted())
    }

    @Test
    fun deletedTracksLoseTheirFile() {
        val dir = tmp.newFolder("lines")
        TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L))
        TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L), listOf(prints[0]))
        assertEquals(listOf("1-3-102.json"), dir.list()!!.sorted())
    }

    // Todo 01a24412: Schreib-/Lesefehler und kaputte Dateien dürfen den Sammler in MapOverlays.sync nicht beenden.

    @Test
    fun truncatedFileIsBuiltAgain() {
        val dir = tmp.newFolder("lines")
        TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L))
        // Stromausfall ohne fsync: Datei mit gültigem Namen, aber abgeschnitten.
        val file = dir.resolve("1-3-102.json")
        file.writeText(file.readText().dropLast(5))
        assertEquals(expected to 3, TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L)))
        assertTrue("neu geschrieben", file.readText().endsWith("}"))
    }

    @Test
    fun fileCutRightAfterAClosingBraceIsBuiltAgain() {
        val dir = tmp.newFolder("lines")
        TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L))
        val file = dir.resolve("1-3-102.json")
        val text = file.readText()
        file.writeText(text.substring(0, text.indexOf("{}") + 2)) // endet mit „}“, ist aber unvollständig
        assertEquals(expected to 3, TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L)))
    }

    @Test
    fun fileWithZeroFilledMiddleIsBuiltAgain() {
        // Stromausfall: Länge und Anfang/Ende stimmen, dazwischen fehlen Seiten (Nullbytes), Klammern zählen gleich.
        val dir = tmp.newFolder("lines")
        TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L))
        val file = dir.resolve("1-3-102.json")
        val bytes = file.readBytes()
        val start = bytes.indexOf('['.code.toByte()) + 1
        for (i in start until bytes.size - 4) bytes[i] = 0
        file.writeBytes(bytes)
        assertEquals(expected to 3, TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L)))
    }

    @Test
    fun unreadableFileIsBuiltAgain() {
        val dir = tmp.newFolder("lines")
        TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L))
        val file = dir.resolve("1-3-102.json")
        file.setReadable(false)
        assumeFalse("als root lesbar", file.canRead())
        assertEquals(expected to 3, TrackFeatureCache(TrackLineFiles(dir)).show(listOf(1L, 2L)))
    }

    @Test
    fun writeFailureStillShowsTheMap() {
        // Ordner nicht anlegbar (wie Speicher voll): Schreiben scheitert, die Karte kommt trotzdem.
        val notADir = tmp.newFile("lines")
        assertEquals(expected to 8, TrackFeatureCache(TrackLineFiles(notADir)).show(listOf(1L, 2L)))
        assertEquals(expected to 8, TrackFeatureCache(TrackLineFiles(notADir)).show(listOf(1L, 2L)))
    }

    @Test
    fun withoutFingerprintNothingIsWritten() {
        val dir = tmp.newFolder("lines")
        val cache = TrackFeatureCache(TrackLineFiles(dir))
        cache.show(listOf(1L), current = emptyList())
        assertEquals(0, dir.list()!!.size)
        assertNull(TrackLineFiles(dir).read(prints[0]))
    }
}

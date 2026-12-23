package de.ctreitges.locuscraft.map

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPOutputStream

/** Abnahme F3: Was die Kartendatei selbst als Quelle nennt, stand bisher nur im „i“ von MapLibre. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PmtilesSourcesTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** So steht es in den Karten von Protomaps (Build 20261221, gelesen am 22.12.2026). */
    private val protomaps = """{"attribution":"<a href=\"https://www.openstreetmap.org/copyright\" target=\"_blank\">&copy; OpenStreetMap</a>","name":"Protomaps Basemap"}"""

    private fun gzip(bytes: ByteArray) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

    private fun read(json: String, compression: Int = 2, length: Long? = null): String? {
        val stored = json.toByteArray().let { if (compression == 2) gzip(it) else it }
        val header = PmtilesFixture.eifelHeader.copyOf()
        ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).putLong(24, header.size.toLong()).putLong(32, length ?: stored.size.toLong())
        header[97] = compression.toByte()
        return PmtilesSources.read(folder.newFile().apply { writeBytes(header + stored) })
    }

    @Test
    fun namesWhatTheFileNamesAsPlainText() {
        assertEquals("© OpenStreetMap", read(protomaps))
        assertEquals("© OpenStreetMap", read(protomaps, compression = 1))
        assertEquals("© Amt & Söhne © OSM", read("""{"attribution":"<b>© Amt &amp; Söhne</b>\n &copy; OSM"}"""))
    }

    @Test
    fun saysNothingWhenTheFileSaysNothingOrIsBroken() {
        assertNull(read("""{"name":"Karte"}"""))
        assertNull(read("""{"attribution":"  "}"""))
        assertNull(read("""{"attribution":null}"""))
        assertNull("kein JSON", read("kaputt"))
        assertNull("kein Objekt", read("[]"))
        assertNull("andere Komprimierung", read(protomaps, compression = 3))
        assertNull("abgeschnitten", read(protomaps, length = 5_000))
        assertNull("unglaubliche Länge", read(protomaps, length = Long.MAX_VALUE))
        assertNull("keine Kartendatei", PmtilesSources.read(folder.newFile().apply { writeBytes(ByteArray(200)) }))
        assertNull("Datei fehlt", PmtilesSources.read(folder.root.resolve("fehlt.pmtiles")))
    }

    /** Eine Kartendatei kommt von außen: Rekursives Lesen brach hier mit StackOverflowError ab. */
    @Test
    fun deeplyNestedMetadataDoNotCrash() {
        val deep = "[".repeat(400_000) + "]".repeat(400_000)
        assertEquals("© OSM", read("""{"extra":$deep,"attribution":"© OSM"}"""))
        assertNull(read("""{"extra":${"[".repeat(400_000)}"""))
    }

    @Test
    fun aHugeTextIsCut() {
        assertEquals(500, read("""{"attribution":"${"x".repeat(100_000)}"}""")!!.length)
    }

    /** Jedes Muster rechnete in `Html.fromHtml` 30 s und mehr, `<p><b>x` schon bei wenigen tausend Zeichen. */
    @Test
    fun manyTagsDoNotKeepThePhoneBusy() {
        val start = System.nanoTime() // @Test(timeout) greift unter Robolectric nicht
        assertEquals("x".repeat(500), read("""{"attribution":"${"<b>x</b>".repeat(32_000)}"}"""))
        assertEquals("x ".repeat(250).trim(), read("""{"attribution":"${"<p><b>x".repeat(4_000)}"}""")!!.trim())
        assertNull(read("""{"attribution":"${"<a".repeat(500_000)}"}"""))
        assertTrue(read("""{"attribution":"${"<<x>p><<x>b>x".repeat(4_000)}"}""")!!.startsWith("<p><b>x<p>"))
        val seconds = (System.nanoTime() - start) / 1_000_000_000
        assertTrue("dauerte $seconds s", seconds < 15)
    }

    @Test
    fun tagsGoAndTheWordsStayApart() {
        assertEquals("© OSM, © Amt", read("""{"attribution":"<a href='https://x.de'>&copy; OSM</a>, <i>© Amt</i>"}"""))
        assertEquals("© OSM © Amt", read("""{"attribution":"&copy; OSM<br/>© Amt"}"""))
        assertEquals("© OSM © Amt", read("""{"attribution":"<p>&copy; OSM</p><P>© Amt</P>"}"""))
        assertEquals("A < B & C", read("""{"attribution":"A &lt; B &amp; C"}"""))
        assertEquals("© OSM", read("""{"attribution":"<img src='data:${"A".repeat(50_000)}'>&copy; OSM<a hr"}"""))
    }
}

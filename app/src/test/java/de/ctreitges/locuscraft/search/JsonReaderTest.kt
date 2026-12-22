package de.ctreitges.locuscraft.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Eigener JSON-Leser für Netz-Antworten (Bedrohungsmodell R13): korrekt lesen, Kaputtes als [JsonException]. */
class JsonReaderTest {
    @Test
    fun readsObjectsListsAndValues() {
        val v = JsonReader.parse("""{"a": [1, -2.5e1, "x\"y\u00fc\n", true, false, null], "b": {}}""")
        assertEquals(mapOf("a" to listOf(1.0, -25.0, "x\"yü\n", true, false, null), "b" to emptyMap<String, Any?>()), v)
    }

    @Test
    fun brokenInputIsJsonException() {
        for (bad in listOf("", "{", "[1,]", "{\"a\" 1}", "nul", "01", "\"offen", "{} x", "[1 2]", "\"a\u0001\"", "\"\\u12\"")) {
            assertThrows(bad, JsonException::class.java) { JsonReader.parse(bad) }
        }
    }

    @Test
    fun unicodeEscapeNeedsFourHexDigits() { // Review PR #24: toIntOrNull(16) nahm Vorzeichen an
        for (bad in listOf("\"\\u-FFF\"", "\"\\u+041\"", "\"\\u 041\"")) {
            assertThrows(bad, JsonException::class.java) { JsonReader.parse(bad) }
        }
        assertEquals("A", JsonReader.parse("\"\\u0041\""))
    }

    @Test
    fun onlyAsciiDigitsAreNumbers() { // Review PR #24: isDigit()/\d nehmen auf Android auch ٦ (U+0666) an → toDouble-Absturz
        for (bad in listOf("[\u0666]", "[5\u0666]", "[\uFF15]")) {
            assertThrows(bad, JsonException::class.java) { JsonReader.parse(bad) }
        }
    }

    @Test
    fun deepNestingIsRejectedWithoutStackOverflow() {
        val deep = "[".repeat(100_000) + "]".repeat(100_000)
        assertThrows(JsonException::class.java) { JsonReader.parse(deep) }
        assertEquals(1, (JsonReader.parse("[".repeat(16) + "]".repeat(16)) as List<*>).size)
    }
}

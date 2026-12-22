package de.ctreitges.locuscraft.search

/** Antwort ist kein gültiges JSON oder sprengt eine Grenze (Bedrohungsmodell R13). */
class JsonException(message: String) : Exception(message)

/**
 * Kleiner JSON-Leser für Antworten aus dem Netz (untrusted, Bedrohungsmodell R13): Objekte werden zu [Map], Listen
 * zu [List], Zahlen zu [Double], dazu [String], [Boolean] und `null`. Verschachtelung höchstens [maxDepth] tief, sonst
 * [JsonException] — kein Stapelüberlauf durch eine Antwort aus tausend `[`. Ohne Android und ohne Fremdbibliothek,
 * damit der Kern auch außerhalb der App (Garmin) läuft. Format nach RFC 8259.
 */
class JsonReader private constructor(private val text: String, private val maxDepth: Int) {
    private var pos = 0

    companion object {
        const val MAX_DEPTH = 16

        fun parse(text: String, maxDepth: Int = MAX_DEPTH): Any? {
            val reader = JsonReader(text, maxDepth)
            val value = reader.value(0)
            reader.skipSpace()
            if (reader.pos != text.length) reader.fail("Text nach dem Ende")
            return value
        }
    }

    private fun fail(what: String): Nothing = throw JsonException("$what an Stelle $pos")

    private fun skipSpace() {
        while (pos < text.length && text[pos] in " \t\r\n") pos++
    }

    private fun value(depth: Int): Any? {
        if (depth > maxDepth) fail("zu tief verschachtelt")
        skipSpace()
        if (pos >= text.length) fail("unerwartetes Ende")
        return when (text[pos]) {
            '{' -> obj(depth)
            '[' -> list(depth)
            '"' -> string()
            't' -> literal("true", true)
            'f' -> literal("false", false)
            'n' -> literal("null", null)
            else -> number()
        }
    }

    private fun obj(depth: Int): Map<String, Any?> {
        pos++ // {
        val map = LinkedHashMap<String, Any?>()
        skipSpace()
        if (peek() == '}') return map.also { pos++ }
        while (true) {
            skipSpace()
            if (peek() != '"') fail("Schlüssel erwartet")
            val key = string()
            skipSpace()
            if (peek() != ':') fail("':' erwartet")
            pos++
            map[key] = value(depth + 1)
            skipSpace()
            when (peek()) {
                ',' -> pos++
                '}' -> return map.also { pos++ }
                else -> fail("',' oder '}' erwartet")
            }
        }
    }

    private fun list(depth: Int): List<Any?> {
        pos++ // [
        val items = ArrayList<Any?>()
        skipSpace()
        if (peek() == ']') return items.also { pos++ }
        while (true) {
            items += value(depth + 1)
            skipSpace()
            when (peek()) {
                ',' -> pos++
                ']' -> return items.also { pos++ }
                else -> fail("',' oder ']' erwartet")
            }
        }
    }

    private fun peek(): Char = if (pos < text.length) text[pos] else fail("unerwartetes Ende")

    private fun literal(word: String, value: Any?): Any? {
        if (!text.startsWith(word, pos)) fail("unbekanntes Wort")
        pos += word.length
        return value
    }

    private fun number(): Double {
        val start = pos
        // Nur ASCII-Ziffern: isDigit() und \d nehmen auf Android auch z. B. ٦ an, toDouble() stürzte dann ab (Review PR #24).
        while (pos < text.length && (text[pos] in '0'..'9' || text[pos] in "+-.eE")) pos++
        val raw = text.substring(start, pos)
        if (!NUMBER.matches(raw)) fail("keine Zahl")
        return raw.toDouble()
    }

    private fun string(): String {
        pos++ // "
        val out = StringBuilder()
        while (true) {
            val c = peek()
            pos++
            when {
                c == '"' -> return out.toString()
                c == '\\' -> {
                    val e = peek()
                    pos++
                    when (e) {
                        '"', '\\', '/' -> out.append(e)
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (pos + 4 > text.length) fail("kurzes \\u")
                            val hex = text.substring(pos, pos + 4)
                            if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) fail("ungültiges \\u")
                            out.append(hex.toInt(16).toChar())
                            pos += 4
                        }
                        else -> fail("unbekanntes Escape")
                    }
                }
                c < ' ' -> fail("Steuerzeichen im Text")
                else -> out.append(c)
            }
        }
    }
}

private val NUMBER = Regex("""-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?""")

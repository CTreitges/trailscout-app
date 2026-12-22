package de.ctreitges.locuscraft.coordinates

import de.ctreitges.locuscraft.track.GeoPoint
import java.text.Normalizer
import kotlin.math.abs

/**
 * Sperre vor der Internet-Suche: Kein Text mit einer Position darf hinaus (Bedrohungsmodell R9) — reine Kotlin-Logik
 * ohne Android. [CoordinateParser] ist streng und lehnt eine Koordinate mit Zusätzen ab; darum fragt die Suche hier.
 *
 * - [mayHoldPosition] urteilt grob und im Zweifel mit Ja: Links, zwei Kommazahlen, Gradzeichen, zwei Himmelsrichtungen
 *   mit Zahlen, UTM/MGRS, Plus-Codes, auch Werte außerhalb des Bereichs.
 * - [read] ist streng: nur eine eindeutige Koordinate, sonst null. Lieber keine Knöpfe als ein falscher Ort.
 */
object CoordinateGuard {
    fun mayHoldPosition(text: String): Boolean {
        if (text.length > MAX_CHARS) return true
        val raw = CoordinateParser.normalize(plain(text))
        if (NUMBER_RANGE.matches(raw)) return false
        when (val strict = CoordinateParser.parse(raw)) {
            is CoordinateResult.Valid -> return true
            is CoordinateResult.Invalid -> if (strict.error in OUT_OF_RANGE) return true
        }
        if (LINK.containsMatchIn(raw) || GRID.any { it.containsMatchIn(raw) } || GRID_NUMBER.findAll(raw).count() >= 2) return true
        val t = shortWords(raw)
        val numbers = NUMBER.findAll(t).toList()
        return numbers.count { it.isDecimal } >= 2 || PRECISE.containsMatchIn(t) || SPLIT_PAIR.containsMatchIn(t) || INTEGER_RUN.containsMatchIn(t) ||
            (numbers.size >= 2 && (DEGREE.containsMatchIn(t) || numbers.any { it.isPreciseBeside(t) })) || hasBothDirections(t, numbers)
    }

    fun read(text: String): GeoPoint? {
        if (text.length > MAX_CHARS) return null
        val raw = CoordinateParser.normalize(plain(text))
        if (NUMBER_RANGE.matches(raw)) return null
        strict(raw)?.let { return it }
        val t = shortWords(raw.replace(GOOGLE_PIN, " $1, $2 ")).replace(Regex("[&~]"), ";")
        val pairs = PAIR.findAll(t).map { m -> if (standsAlone(t, m)) strict(m.value) else null }.toList()
        val first = pairs.firstOrNull() ?: return null
        // Mehrere Schreibweisen desselben Orts (Teilen-Text, Karten-Link) sind eindeutig, zwei Orte nicht.
        return first.takeIf { pairs.all { it != null && abs(it.lat - first.lat) < SAME && abs(it.lon - first.lon) < SAME } }
    }

    private fun strict(text: String): GeoPoint? = (CoordinateParser.parse(text) as? CoordinateResult.Valid)?.point

    /** Unsichtbare Zeichen weg, fremde Ziffern und breite Zeichen als ASCII, `%2C` aus Links aufgelöst. */
    private fun plain(text: String): String {
        val out = StringBuilder()
        Normalizer.normalize(text, Normalizer.Form.NFC).codePoints().forEach { c ->
            when {
                Character.getType(c) == Character.FORMAT.toInt() || c in 0xFE00..0xFE0F -> Unit
                Character.isDigit(c) -> out.append(Character.digit(c, 10))
                c in 0xFF01..0xFF5E -> out.append((c - 0xFEE0).toChar())
                Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c) -> out.append(' ')
                else -> out.appendCodePoint(c)
            }
        }
        // Selbst aufgelöst: `java.net` bleibt den Netz-Klassen vorbehalten (NetworkBoundaryTest).
        return out.replace(ESCAPED) { m -> m.value.split('%').drop(1).map { it.toInt(16).toByte() }.toByteArray().decodeToString() }
    }

    /** Ausgeschriebene Wörter in die Zeichen, die [CoordinateParser] kennt: „Nord“ → N, „Länge“ → E, „Grad“ → °. */
    private fun shortWords(text: String): String {
        var t = text
        val both = DIRECTION_WORDS.fold(text) { s, (word, letter) -> s.replace(word, letter) }.also { t = it }
            .let { NORTH_SOUTH.containsMatchIn(it) && EAST_WEST.containsMatchIn(it) }
        for ((label, plus, minus) in LABELS) {
            // „Breite 50° N“: Die Richtung steht schon da. „lat=-33.8“: Das Minus wird zur Richtung.
            t = if (both) t.replace(label, " ") else t.replace(Regex(label.pattern + "-(?=\\d)"), "$minus ").replace(label, "$plus ")
        }
        return UNIT_WORDS.fold(t) { s, (word, mark) -> s.replace(word, mark) }
    }

    private val MatchResult.isDecimal get() = value.any { it == '.' || it == ',' }

    /** Eine genaue Kommazahl neben einer weiteren Zahl; „Hauptstraße 12,53520 Adenau“ ist Hausnummer und Postleitzahl. */
    private fun MatchResult.isPreciseBeside(t: String): Boolean {
        val digits = if (isDecimal) value.length - 1 - value.indexOfAny(charArrayOf('.', ',')) else 0
        val postcode = ',' in value && digits in 4..5 && TOWN.matchesAt(t, range.last + 1)
        return digits >= 3 && !postcode
    }

    /** Eine Zahl mit N/S und eine andere mit O/E/W. „S 3 Ost“ hat nur eine Zahl, „Haus 3 Nord“ nur eine Richtung. */
    private fun hasBothDirections(t: String, numbers: List<MatchResult>): Boolean {
        fun beside(letters: String) = numbers.filter { n ->
            Regex("(?<!\\p{L})[$letters]\\s*[=:]?\\s*[+-]?$").containsMatchIn(t.substring(0, n.range.first)) ||
                Regex("^\\s*[°'\"]?\\s*[$letters](?!\\p{L})").containsMatchIn(t.substring(n.range.last + 1))
        }
        val lat = beside("NS")
        val lon = beside("EOW")
        return lat.any { a -> lon.any { it !== a } }
    }

    /** Nichts daneben, was zur Koordinate gehören könnte: keine weitere Zahl, keine einzelne Himmelsrichtung. */
    private fun standsAlone(t: String, m: MatchResult): Boolean {
        val before = t.substring(0, m.range.first).trimEnd()
        val after = t.substring(m.range.last + 1).trimStart()
        val named = m.value.first().isLetter() // „… 6.9534 N 50° …“: Mit der Richtung beginnt etwas Neues.
        return m.value.count { it == '°' } in setOf(0, 2) && (named || before.lastOrNull()?.isDigit() != true) && after.firstOrNull()?.isDigit() != true &&
            !Regex("(?<!\\p{L})[NSEOW]$").containsMatchIn(before) && !Regex("^[NSEOW](?![\\p{L}]|\\s*\\d)").containsMatchIn(after)
    }

    /** Kein Suchtext ist so lang; ein versehentlich eingefügtes Dokument soll das Tippen nicht aufhalten. */
    private const val MAX_CHARS = 1000
    private const val SAME = 0.0005 // Grad, rund 50 m: Rundung der verschiedenen Schreibweisen
    private val OUT_OF_RANGE = setOf(CoordinateError.LATITUDE, CoordinateError.LONGITUDE, CoordinateError.MINUTES, CoordinateError.SECONDS)

    /** „12-14“: Hausnummern oder Postleitzahlen von bis, keine Koordinate. */
    private val NUMBER_RANGE = Regex("""\d{1,5}\s*[-–]\s*\d{1,5}""")
    private val ESCAPED = Regex("""(?:%[0-9A-Fa-f]{2})+""")
    private val NUMBER = Regex("""\d+(?:[.,]\d+)?""")

    /** So genau ist keine andere Zahl; mit Komma erst ab 6 Stellen, wegen „12,53520 Adenau“. */
    private val PRECISE = Regex("""\d\.\d{4}|\d,\d{6}""")
    private val TOWN = Regex("""\s+\p{L}{2}""")
    private val DEGREE = Regex("""\d\s*°""")

    /** „50 23 10 7 0 40“, „50:23:10 7:00:40“: mindestens vier kurze Zahlen ohne Wort dazwischen. */
    private val INTEGER_RUN = Regex("""(?<!\d)\d{1,3}(?!\d)(?:[^\p{L}\d]+\d{1,3}(?!\d)){3}""")

    /**
     * „50, 3467 6, 9534“: zwei Kommazahlen mit Leerzeichen am Komma. Dazwischen dürfen nur Zeichen, Himmelsrichtungen und
     * „und“ stehen, sonst wären zwei Anschriften gesperrt; ab 3 Nachkommastellen, wegen „Hauptstraße 10, 12, 14, 53520 Adenau“.
     */
    private const val SPLIT = """(?<!\d)\d{1,3}\s*[.,]\s*\d{3,}(?!\d)"""
    private val SPLIT_PAIR = Regex("""$SPLIT[^\p{L}\d]*(?:(?:[NSEOW]|UND)(?!\p{L})[^\p{L}\d]*){0,2}$SPLIT""")
    private val LINK = Regex("""[A-Z][A-Z0-9+.-]*://|(?<!\p{L})GEO:|WWW\.|GOO\.GL|OSM\.ORG|OPENSTREETMAP\.|GOOGLE\.\w+/|MAPS\.APPLE|W3W\.CO|///""")

    /** Rechts- und Hochwert (UTM, Gauß-Krüger, Schweizer Gitter). */
    private val GRID_NUMBER = Regex("""(?<!\d)\d{6,8}(?!\d)""")
    private val GRID = listOf(
        Regex("""(?<![\p{L}\d])\d{1,2}\s?[C-HJ-NP-X]\s?\d{6}"""), // UTM: 32U 354321 5578901
        Regex("""(?<![\p{L}\d])\d{1,2}\s?[C-HJ-NP-X]\s?[A-HJ-NP-Z]{2}\s?(?:(?:\d\d){2,5}|\d{2,5}\s\d{2,5})(?!\d)"""), // MGRS: 32U LB 54321 78901
        Regex("""(?<![A-Z\d])[2-9CFGHJMPQRVWX]{4,8}\+[2-9CFGHJMPQRVWX]{2,3}(?![A-Z\d])"""), // Plus-Code: 9F29VXW2+MJ
    )

    private fun word(pattern: String) = Regex("(?<!\\p{L})(?:$pattern)(?!\\p{L})")
    private val DIRECTION_WORDS = listOf(
        word("""N(?:Ö|OE)RDL(?:ICHER?|\.)?\s*(?:BREITE|BR\.?)?|N\.?\s?BR\.?|NORD|NORDEN|NORTH""") to "N",
        word("""S(?:Ü|UE)DL(?:ICHER?|\.)?\s*(?:BREITE|BR\.?)?|S\.?\s?BR\.?|SÜD|SUED|SÜDEN|SOUTH""") to "S",
        word("""(?:Ö|OE)STL(?:ICHER?|\.)?\s*(?:LÄNGE|LAENGE|L\.?)?|[ÖO]\.\s?L\.?|OST|OSTEN|EAST""") to "E",
        word("""WESTL(?:ICHER?|\.)?\s*(?:LÄNGE|LAENGE|L\.?)?|W\.\s?L\.?|WEST|WESTEN""") to "W",
    )
    private val NORTH_SOUTH = Regex("""(?<!\p{L})[NS](?!\p{L})""")
    private val EAST_WEST = Regex("""(?<!\p{L})[EOW](?!\p{L})""")
    private val LABELS = listOf(
        Triple(Regex("""(?<!\p{L})(?:(?:GEOGRAPHISCHE\s+)?BREITE(?:NGRAD)?|M?LAT(?:ITUDE)?)(?!\p{L})[\s=:"]*"""), "N", "S"),
        Triple(Regex("""(?<!\p{L})(?:(?:GEOGRAPHISCHE\s+)?L(?:Ä|AE)NGE(?:NGRAD)?|M?LON(?:G|GITUDE)?|LNG)(?!\p{L})[\s=:"]*"""), "E", "W"),
    )
    private val UNIT_WORDS = listOf(
        Regex("""(?<=\d)\s*(?:GRAD|DEGREES?|DEG)(?!\p{L})|(?<=\d)D(?=\d)""") to "°",
        Regex("""(?<=\d)\s*(?:MINUTEN?|MINUTES?|MIN)(?!\p{L})""") to "'",
        Regex("""(?<=\d)\s*(?:SEKUNDEN?|SECONDS?|SEK|SEC)(?!\p{L})""") to "\"",
    )

    /** Ziel in einem Google-Link: `!3d50.3467!4d6.9534`; davor steht nur die Mitte des Ausschnitts. */
    private val GOOGLE_PIN = Regex("""!3D(-?[\d.]+)!4D(-?[\d.]+)""")

    private const val N = """\d{1,2}(?:[.,]\d+)?"""

    /** Ohne Himmelsrichtung zählt nur eine Kommazahl oder ein Wert mit Gradzeichen, mit Richtung auch „50 23.167“. */
    private const val PLAIN = """[+-]?\d{1,3}(?:[.,]\d+(?:\s*°)?|\s*°(?:\s*$N\s*'?(?:\s*$N\s*"?)?)?)"""
    private const val WITH = """\d{1,3}(?:[.,]\d+)?(?:\s*°)?(?:\s*$N\s*'?(?:\s*$N\s*"?)?)?"""
    private const val GAP = """[\s,;/|]*"""
    private val PAIR = Regex(
        """(?<!\p{L})[NSEOW]\s*$WITH$GAP[NSEOW]\s*$WITH(?!\d)""" +
            """|(?<![\d.,])$WITH\s*[NSEOW]$GAP$WITH\s*[NSEOW](?!\p{L})""" +
            """|(?<![\d.,+-])$PLAIN(?:\s*[,;/|]\s*|\s+-\s+|\s+)$PLAIN(?!\d)""",
    )
}

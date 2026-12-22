package de.ctreitges.locuscraft.coordinates

import de.ctreitges.locuscraft.track.GeoPoint
import kotlin.math.abs

/** Warum eine Eingabe keine Koordinate ist; der Text am Feld kommt aus den App-Texten. */
enum class CoordinateError {
    EMPTY,
    UNKNOWN_CHARACTER,
    NOT_TWO_VALUES,
    BAD_FORMAT,
    MINUTES,
    SECONDS,
    HEMISPHERE,
    LATITUDE,
    LONGITUDE,
}

sealed interface CoordinateResult {
    data class Valid(val point: GeoPoint) : CoordinateResult
    data class Invalid(val error: CoordinateError) : CoordinateResult
}

/**
 * Liest eine Koordinate, wie man sie abschreibt oder per SMS bekommt — reine Kotlin-Logik ohne Android
 * (Garmin-Leitplanke). Erst Breite, dann Länge; mit Himmelsrichtungen auch umgekehrt.
 *
 * - Dezimal: `50.38611, 7.01111` · `50,38611 7,01111` · `-33.9; 151.2` · `50.38611° N 7.01111° E`
 * - Grad/Minuten: `N 50° 23.167' E 7° 0.667'` · `N50 23,167 O7 0,667`
 * - Grad/Minuten/Sekunden: `50°23'10.0"N 7°0'40.0"E` (auch mit ′ ″) · `50 23 10,0 7 0 40,0`
 *
 * Komma oder Punkt als Dezimalzeichen; Komma, Semikolon, Schrägstrich oder freistehender Strich trennen Breite und Länge. Richtungen
 * N/S und E/O/W (O = Ost), vorn oder hinten; ohne Richtung zählt das Minus. Nur der letzte Wert eines Teils darf
 * Nachkommastellen haben.
 */
object CoordinateParser {
    fun parse(input: String): CoordinateResult {
        val text = normalize(input)
        if (text.isBlank()) return invalid(CoordinateError.EMPTY)
        val tokens = tokenize(text) ?: return invalid(CoordinateError.UNKNOWN_CHARACTER)
        val groups = when (val split = split(tokens)) {
            is Split.Groups -> split
            is Split.Error -> return invalid(split.error)
        }
        val first = when (val v = value(groups.first)) {
            is Part.Ok -> v
            is Part.Error -> return invalid(v.error)
        }
        val second = when (val v = value(groups.second)) {
            is Part.Ok -> v
            is Part.Error -> return invalid(v.error)
        }
        val (lat, lon) = when {
            first.hemisphere == null && second.hemisphere == null -> first.degrees to second.degrees
            first.hemisphere?.isLatitude == true && second.hemisphere?.isLatitude == false -> first.degrees to second.degrees
            first.hemisphere?.isLatitude == false && second.hemisphere?.isLatitude == true -> second.degrees to first.degrees
            else -> return invalid(CoordinateError.HEMISPHERE)
        }
        if (abs(lat) > 90.0) return invalid(CoordinateError.LATITUDE)
        if (abs(lon) > 180.0) return invalid(CoordinateError.LONGITUDE)
        return CoordinateResult.Valid(GeoPoint(lat, lon))
    }

    private fun invalid(error: CoordinateError) = CoordinateResult.Invalid(error)

    /** Gleiche Zeichen vereinheitlichen: Strich-Varianten, Grad-Varianten, zwei Apostrophe = Sekunden. */
    internal fun normalize(input: String): String = input.trim().uppercase()
        .replace(Regex("[′’´`‘]"), "'")
        .replace("''", "\"")
        .replace(Regex("[″“”„]"), "\"")
        .replace(Regex("[º˚]"), "°")
        .replace('−', '-')

    private sealed interface Token
    private data class Num(val value: Double, val fraction: Boolean) : Token
    private data object Minus : Token
    private data object Plus : Token
    private data class Mark(val position: Int) : Token // 0 = Grad, 1 = Minuten, 2 = Sekunden
    private data class Hemi(val letter: Char) : Token {
        val isLatitude get() = letter == 'N' || letter == 'S'
        val negative get() = letter == 'S' || letter == 'W'
    }
    private data object Sep : Token

    private val NUMBER = Regex("""\d+(?:[.,]\d+)?""")

    private fun tokenize(text: String): List<Token>? {
        val tokens = mutableListOf<Token>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val number = NUMBER.matchAt(text, i)
            when {
                number != null -> {
                    tokens += Num(number.value.replace(',', '.').toDouble(), fraction = number.value.any { it == '.' || it == ',' })
                    i = number.range.last
                }
                c.isWhitespace() -> Unit
                // „50.3 - 6.9“: Strich ohne Zahl direkt dahinter trennt die Werte (sonst läge der Punkt auf der Westhalbkugel).
                c == '-' -> tokens += if (text.getOrNull(i + 1)?.isDigit() == true) Minus else Sep
                c == '+' -> tokens += Plus
                c == '°' -> tokens += Mark(0)
                c == '\'' -> tokens += Mark(1)
                c == '"' -> tokens += Mark(2)
                c in "NSEOW" -> tokens += Hemi(if (c == 'O') 'E' else c)
                c in ",;/|" -> tokens += Sep
                else -> return null
            }
            i++
        }
        return tokens
    }

    private sealed interface Split {
        data class Groups(val first: Group, val second: Group) : Split
        data class Error(val error: CoordinateError) : Split
    }
    private data class Group(val tokens: List<Token>, val hemisphere: Hemi?)

    /** Breite und Länge trennen: über Himmelsrichtungen, sonst über ein Trennzeichen, Gradzeichen oder die Zahlenmenge. */
    private fun split(tokens: List<Token>): Split {
        val hemis = tokens.indices.filter { tokens[it] is Hemi }
        if (hemis.isNotEmpty()) {
            if (hemis.size != 2) return Split.Error(CoordinateError.HEMISPHERE)
            val (h0, h1) = hemis
            val a = tokens[h0] as Hemi
            val b = tokens[h1] as Hemi
            return if (h0 == 0) {
                Split.Groups(Group(tokens.subList(1, h1).withoutSep(), a), Group(tokens.subList(h1 + 1, tokens.size).withoutSep(), b))
            } else if (h1 == tokens.lastIndex) {
                Split.Groups(Group(tokens.subList(0, h0).withoutSep(), a), Group(tokens.subList(h0 + 1, h1).withoutSep(), b))
            } else {
                Split.Error(CoordinateError.BAD_FORMAT)
            }
        }
        val seps = tokens.indices.filter { tokens[it] == Sep }
        if (seps.size > 1) return Split.Error(CoordinateError.BAD_FORMAT)
        if (seps.size == 1) {
            val at = seps[0]
            return Split.Groups(Group(tokens.subList(0, at), null), Group(tokens.subList(at + 1, tokens.size), null))
        }
        val numbers = tokens.indices.filter { tokens[it] is Num }
        val degreeMarks = tokens.indices.filter { tokens[it] == Mark(0) }
        val secondStart = when {
            degreeMarks.size == 2 -> numbers.lastOrNull { it < degreeMarks[1] }
            numbers.size in setOf(2, 4, 6) -> numbers[numbers.size / 2]
            else -> null
        } ?: return Split.Error(CoordinateError.NOT_TWO_VALUES)
        val at = if (secondStart > 0 && (tokens[secondStart - 1] == Minus || tokens[secondStart - 1] == Plus)) secondStart - 1 else secondStart
        return Split.Groups(Group(tokens.subList(0, at), null), Group(tokens.subList(at, tokens.size), null))
    }

    private fun List<Token>.withoutSep() = filter { it != Sep }

    private sealed interface Part {
        class Ok(val degrees: Double, val hemisphere: Hemi?) : Part
        class Error(val error: CoordinateError) : Part
    }

    /** Ein Teil (Breite oder Länge): Vorzeichen, dann 1–3 Zahlen mit passenden Zeichen ° ' ". */
    private fun value(group: Group): Part {
        val tokens = group.tokens
        var i = 0
        var negative = false
        var signed = false
        if (tokens.firstOrNull() == Minus || tokens.firstOrNull() == Plus) {
            negative = tokens[0] == Minus
            signed = true
            i++
        }
        val parts = mutableListOf<Num>()
        while (i < tokens.size) {
            val num = tokens[i] as? Num ?: return Part.Error(CoordinateError.BAD_FORMAT)
            val mark = tokens.getOrNull(i + 1) as? Mark
            if (mark != null && mark.position != parts.size) return Part.Error(CoordinateError.BAD_FORMAT)
            parts += num
            i += if (mark != null) 2 else 1
        }
        if (parts.isEmpty()) return Part.Error(CoordinateError.NOT_TWO_VALUES)
        if (parts.size > 3) return Part.Error(CoordinateError.BAD_FORMAT)
        if (parts.dropLast(1).any { it.fraction }) return Part.Error(CoordinateError.BAD_FORMAT)
        if (parts.size >= 2 && parts[1].value >= 60.0) return Part.Error(CoordinateError.MINUTES)
        if (parts.size == 3 && parts[2].value >= 60.0) return Part.Error(CoordinateError.SECONDS)
        if (signed && group.hemisphere != null) return Part.Error(CoordinateError.HEMISPHERE)
        val degrees = parts[0].value + (parts.getOrNull(1)?.value ?: 0.0) / 60.0 + (parts.getOrNull(2)?.value ?: 0.0) / 3600.0
        val sign = if (negative || group.hemisphere?.negative == true) -1.0 else 1.0
        return Part.Ok(sign * degrees, group.hemisphere)
    }
}

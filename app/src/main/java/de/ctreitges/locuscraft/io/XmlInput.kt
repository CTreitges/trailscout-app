package de.ctreitges.locuscraft.io

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

// Context7: Android XmlPullParser (developer.android.com/reference/org/xmlpull/v1/XmlPullParser) — nextToken() meldet
// zusätzlich DOCDECL, ENTITY_REF, CDSECT, COMMENT; Namensräume per FEATURE_PROCESS_NAMESPACES.

/** Gelesene Bytes über der Grenze (T5); eine IOException, damit sie durch Reader und Parser durchgereicht wird. */
internal class TooLargeException : IOException("zu groß")

/** Liest höchstens [limit] Bytes und wirft danach [TooLargeException], statt still abzuschneiden. */
internal class LimitedInputStream(input: InputStream, private val limit: Long) : FilterInputStream(input) {
    private var count = 0L

    override fun read(): Int {
        val b = super.read()
        if (b >= 0) add(1)
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b, off, len)
        if (n > 0) add(n.toLong())
        return n
    }

    override fun skip(n: Long): Long {
        val skipped = super.skip(n)
        add(skipped)
        return skipped
    }

    private fun add(n: Long) {
        count += n
        if (count > limit) throw TooLargeException()
    }
}

/**
 * Pull-Parser mit Namensräumen. Fremde Dateien laufen nur über [step], das jede DOCTYPE-Angabe ablehnt, bevor eine
 * Entität aufgelöst wird (T1 XXE, T2 Entitäten-Bombe). Der Parser lädt nie etwas nach.
 */
internal fun newParser(input: InputStream): XmlPullParser = Xml.newPullParser().apply {
    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    setInput(input, null) // Kodierung aus der XML-Deklaration bzw. UTF-8
}

/** Nächstes Ereignis wie `next()`, aber DOCTYPE → [GeoError.UNSAFE]; Text, CDATA und Entitäten kommen als TEXT. */
internal fun XmlPullParser.step(): Int {
    while (true) {
        when (val token = nextToken()) {
            XmlPullParser.DOCDECL -> throw GeoReadException(GeoError.UNSAFE)
            XmlPullParser.START_TAG, XmlPullParser.END_TAG, XmlPullParser.END_DOCUMENT -> return token
            XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> return XmlPullParser.TEXT
            else -> Unit // Kommentar, Verarbeitungsanweisung, Leerraum
        }
    }
}

/** Steht auf einem START_TAG: überspringt das Element samt Inhalt (unbekannte Elemente und Erweiterungen, T13). */
internal fun XmlPullParser.skipElement() {
    var depth = 1
    while (depth > 0) {
        when (step()) {
            XmlPullParser.START_TAG -> depth++
            XmlPullParser.END_TAG -> depth--
            XmlPullParser.END_DOCUMENT -> throw GeoReadException(GeoError.UNREADABLE)
        }
    }
}

/**
 * Steht auf einem START_TAG: Text des Elements (verschachtelte Elemente werden übersprungen), gekürzt auf [max]
 * Zeichen und ohne Steuerzeichen außer Zeilenumbruch und Tab (T6). Endet auf dem passenden END_TAG.
 */
internal fun XmlPullParser.readText(max: Int = Int.MAX_VALUE): String {
    val sb = StringBuilder()
    while (true) {
        when (step()) {
            XmlPullParser.TEXT -> {
                val t = text ?: throw GeoReadException(GeoError.UNREADABLE) // unbekannte Entität
                if (sb.length < max) sb.append(t, 0, minOf(t.length, max - sb.length))
            }
            XmlPullParser.START_TAG -> skipElement()
            XmlPullParser.END_TAG -> return clean(sb)
            XmlPullParser.END_DOCUMENT -> throw GeoReadException(GeoError.UNREADABLE)
        }
    }
}

private fun clean(sb: StringBuilder): String {
    val s = sb.trim()
    if (s.none { it < ' ' && it != '\n' && it != '\t' }) return s.toString()
    return s.filter { it >= ' ' || it == '\n' || it == '\t' }.toString()
}

/** Kinder des aktuellen Elements durchgehen; [onChild] muss auf dem END_TAG des Kindes enden (readText/skipElement). */
internal inline fun XmlPullParser.children(onChild: () -> Unit) {
    while (true) {
        when (step()) {
            XmlPullParser.START_TAG -> onChild()
            XmlPullParser.END_TAG -> return
            XmlPullParser.END_DOCUMENT -> throw GeoReadException(GeoError.UNREADABLE)
        }
    }
}

/**
 * Endliche Zahl oder null. Direkt über `Double.parseDouble` statt `toDoubleOrNull` (das vorher einen großen regulären
 * Ausdruck prüft — beim Mengentest auf dem Gerät spürbar langsam).
 */
internal fun String.toFiniteDouble(): Double? = try {
    java.lang.Double.parseDouble(trim()).takeIf { it.isFinite() }
} catch (e: NumberFormatException) {
    null
}

/** ISO-8601-Zeit („2026-11-30T23:19:35.647Z“, mit Versatz oder ohne Zone = UTC) in ms; Unlesbares → null. */
internal fun parseTime(text: String): Long? {
    val s = text.trim()
    utcMillis(s)?.let { return it }
    return try {
        OffsetDateTime.parse(s).toInstant().toEpochMilli()
    } catch (e: DateTimeParseException) {
        try {
            LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (e: DateTimeParseException) {
            null
        }
    }
}

/**
 * Schneller Weg für die übliche Form „yyyy-MM-ddTHH:mm:ss[.f…]Z“ (GPX-Standard, fast alle Apps) ohne den Formatierer
 * von java.time; alles andere (Versatz, ohne Zone, Ungültiges) → null und damit der allgemeine Weg.
 */
internal fun utcMillis(s: String): Long? {
    if (s.length < 20 || s.last() != 'Z' || s[4] != '-' || s[7] != '-' || s[10] != 'T' || s[13] != ':' || s[16] != ':') return null
    fun digits(from: Int, to: Int): Int {
        var v = 0
        for (i in from until to) {
            val d = s[i] - '0'
            if (d !in 0..9) return -1
            v = v * 10 + d
        }
        return v
    }
    val year = digits(0, 4)
    val month = digits(5, 7)
    val day = digits(8, 10)
    val hour = digits(11, 13)
    val minute = digits(14, 16)
    val second = digits(17, 19)
    if (year < 0 || month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
    var millis = 0
    if (s.length > 20) {
        val end = s.length - 1 // Stelle des „Z“
        if (s[19] != '.' || end == 20 || end - 20 > 9) return null // java.time erlaubt höchstens 9 Stellen
        for (i in 20 until end) if (s[i] !in '0'..'9') return null
        // Nur die ersten drei Nachkommastellen zählen (ms, abgeschnitten wie Instant.toEpochMilli).
        millis = s.substring(20, minOf(end, 23)).padEnd(3, '0').toInt()
    }
    val epochDay = try {
        LocalDate.of(year, month, day).toEpochDay()
    } catch (e: DateTimeException) { // 30. Februar u. Ä.
        return null
    }
    return ((epochDay * 86_400 + hour * 3_600 + minute * 60 + second) * 1_000) + millis
}

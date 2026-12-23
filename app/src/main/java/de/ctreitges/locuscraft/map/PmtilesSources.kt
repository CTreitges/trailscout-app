package de.ctreitges.locuscraft.map

import android.text.Html
import android.util.JsonReader
import android.util.JsonToken
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

/**
 * Wen eine PMTiles-Datei selbst als Quelle nennt: `attribution` in ihren Metadaten. Dasselbe zeigte das „i“ von MapLibre,
 * das die App ausblendet. Die Datei kommt von außen: Gelesen wird nur begrenzt viel, HTML wird zu reinem Text.
 *
 * Spezifikation: github.com/protomaps/PMTiles, spec/v3 — Metadaten sind JSON, Offset und Länge als uint64 ab Byte 24, ihre
 * Komprimierung in Byte 97 (1 = keine, 2 = gzip).
 */
object PmtilesSources {
    private const val METADATA_OFFSET = 24
    private const val COMPRESSION_OFFSET = 97
    private const val NONE = 1
    private const val GZIP = 2
    private const val MAX_JSON_BYTES = 2 * 1024 * 1024
    private const val MAX_TEXT = 500

    private const val MAX_HTML = 4_000

    /**
     * Tags gehen vor dem Umwandeln weg: `Html.fromHtml` braucht für verschachtelte Tags sehr lange, schon 4000 Zeichen
     * `<p><b>` mehrere Sekunden. Übrig bleiben ihm Zeichen wie `&copy;`; ein `<`, das stehen bleibt, ist Text, auch
     * wenn aus `<<x>p>` erst durch das Entfernen ein Tag würde. Ein Umbruch trennt Wörter, darum ein Leerzeichen.
     */
    private val BREAKS = Regex("<(?:br|/?(?:p|div|li|ul|ol|h[1-6]|tr|td))\\b[^>]*>?", RegexOption.IGNORE_CASE)
    private val TAGS = Regex("</?[a-zA-Z!][^>]*>?")

    /** null, wenn die Datei nichts nennt oder ihre Metadaten nicht lesbar sind. */
    fun read(file: File): String? = try {
        metadata(file)?.let(::attribution)?.let(::plain)
    } catch (_: IOException) {
        null
    } catch (_: IllegalStateException) { // anderer Aufbau als erwartet
        null
    }

    /** JsonReader statt JSONObject: Der liest ohne Rekursion, tief verschachteltes JSON lässt die App nicht abstürzen. */
    // Context7: Android JsonReader — beginObject, nextName, peek, skipValue; Fehler als IOException oder IllegalStateException.
    private fun attribution(json: String): String? = JsonReader(StringReader(json)).use { reader ->
        reader.beginObject()
        while (reader.hasNext()) {
            if (reader.nextName() == "attribution" && reader.peek() == JsonToken.STRING) return reader.nextString()
            reader.skipValue()
        }
        null
    }

    private fun metadata(file: File): String? = RandomAccessFile(file, "r").use { input ->
        val header = ByteArray(PmtilesHeader.SIZE)
        input.readFully(header)
        if (PmtilesHeader.read(header) == null) return null
        val numbers = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val offset = numbers.getLong(METADATA_OFFSET)
        val length = numbers.getLong(METADATA_OFFSET + 8)
        if (offset < 0 || length !in 1..MAX_JSON_BYTES) return null
        input.seek(offset)
        val stored = ByteArray(length.toInt()).also(input::readFully)
        val json = when (header[COMPRESSION_OFFSET].toInt()) {
            NONE -> stored
            GZIP -> GZIPInputStream(ByteArrayInputStream(stored)).use { it.readNBytes(MAX_JSON_BYTES) }
            else -> return null
        }
        String(json, Charsets.UTF_8)
    }

    private fun plain(html: String): String? {
        val text = html.replace(BREAKS, " ").replace(TAGS, "").replace("<", "&lt;").take(MAX_HTML)
        return Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim().take(MAX_TEXT).ifEmpty { null }
    }
}

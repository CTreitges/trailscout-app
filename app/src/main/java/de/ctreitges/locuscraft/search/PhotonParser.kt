package de.ctreitges.locuscraft.search

import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Ein Treffer der Ortssuche: [name] groß, [area] (Straße, Ort, Land) klein darunter, [point] für die Karte und
 * [zoom] passend zur Art (Land weit, Haus nah).
 */
data class Place(val name: String, val area: String, val point: GeoPoint, val zoom: Double = PhotonParser.STREET_ZOOM)

/**
 * Liest die GeoJSON-Antwort von Photon (`/api`) als untrusted Daten (Bedrohungsmodell R13): höchstens [MAX_HITS]
 * Treffer, Koordinaten nur im gültigen Bereich, Texte ohne Steuer- und Richtungszeichen und auf [MAX_TEXT] Zeichen
 * gekürzt. Einzelne kaputte Treffer werden übersprungen; ist die Antwort als Ganzes kaputt, gibt es [JsonException].
 *
 * Quelle: Photon-Doku (Context7: /komoot/photon, `docs/api-v1.md`, `GeoJsonFields`) und die Antwort von
 * photon.komoot.io am 02.12.2026 auf „Nürburg“ (7 Treffer, `geometry.coordinates` = [Länge, Breite]).
 */
object PhotonParser {
    const val MAX_HITS = 10
    const val MAX_TEXT = 80

    /** Wegebene wie beim Sprung zu Koordinaten (`MapCamera.JUMP_ZOOM`). */
    const val STREET_ZOOM = 16.0

    fun parse(json: String): List<Place> {
        val root = JsonReader.parse(json) as? Map<*, *> ?: throw JsonException("kein Objekt")
        val features = root["features"] as? List<*> ?: throw JsonException("keine features")
        return features.asSequence().mapNotNull { place(it as? Map<*, *>) }.take(MAX_HITS).toList()
    }

    private fun place(feature: Map<*, *>?): Place? {
        val props = feature?.get("properties") as? Map<*, *> ?: return null
        val point = point(feature["geometry"] as? Map<*, *>) ?: return null
        fun text(key: String) = clean(props[key] as? String)

        val street = listOfNotNull(text("street"), text("housenumber")).joinToString(" ").ifEmpty { null }
        val city = text("city") ?: text("locality") ?: text("district")
        val name = text("name") ?: street ?: city ?: text("county") ?: text("state") ?: return null
        // Ohne Ortsfeld ist der Treffer meist der Ort selbst: mit Postleitzahl „54550 Daun“, sonst der Landkreis
        // (Container 02.12.: vorher stand dort nur „54550“).
        val postcode = text("postcode")
        val town = when {
            city != null -> listOfNotNull(postcode, city).joinToString(" ")
            postcode != null -> "$postcode $name"
            else -> text("county")
        }
        // Bundesland in Deutschland, sonst das Land — so ist „Neustadt“ in Hessen von dem in Sachsen zu unterscheiden.
        val region = if (text("countrycode") == "DE") text("state") else text("country")
        val area = listOfNotNull(street, town, region).filter { it != name }.distinct().joinToString(", ")
        return Place(name, shorten(area), point, ZOOM_BY_TYPE[props["type"] as? String] ?: STREET_ZOOM)
    }

    /** Photon-Feld `type` → Kartenzoom: ein Land weit, ein Ort mittel, Straße und Haus auf Wegebene (/code-review PR #24). */
    private val ZOOM_BY_TYPE = mapOf(
        "country" to 5.0,
        "state" to 7.0,
        "county" to 9.0,
        "city" to 13.0,
        "district" to 14.0,
        "locality" to 15.0,
    )

    private fun point(geometry: Map<*, *>?): GeoPoint? {
        if (geometry?.get("type") != "Point") return null
        val c = geometry["coordinates"] as? List<*> ?: return null
        if (c.size < 2) return null
        val lon = c[0] as? Double ?: return null
        val lat = c[1] as? Double ?: return null
        if (lat.isNaN() || lon.isNaN() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return GeoPoint(lat, lon)
    }

    /**
     * Je Code-Point (auch außerhalb der BMP, /code-review PR #24): Leerraum aller Art (Zeilenumbruch, U+2028/2029,
     * geschütztes Leerzeichen) wird ein Leerzeichen; Steuerzeichen, unsichtbare Format-Zeichen (Kategorie Cf:
     * Richtungsmarken, Nullbreite, BOM, Tag-Zeichen) und einzelne Surrogate fallen weg. ZWJ/ZWNJ bleiben, sie gehören
     * zu Emoji-Folgen und Schreibweisen (Persisch, indische Schriften). Gekürzt auf [MAX_TEXT] Zeichen, null für leeren
     * Text. Auch für andere fremde Anzeigetexte (Dateiname in der Karten-Rückfrage).
     */
    internal fun clean(raw: String?): String? {
        if (raw == null) return null
        val out = StringBuilder()
        raw.codePoints().forEach { cp ->
            when {
                Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> out.append(' ')
                cp == ZWNJ || cp == ZWJ -> out.appendCodePoint(cp)
                cp in SURROGATES || Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT.toInt() -> Unit
                else -> out.appendCodePoint(cp)
            }
        }
        val text = out.replace(SPACES, " ").trim()
        return if (text.isEmpty()) null else shorten(text)
    }

    private const val ZWNJ = 0x200C
    private const val ZWJ = 0x200D
    private val SURROGATES = 0xD800..0xDFFF

    /** Auf [MAX_TEXT] Zeichen mit „…“; ein Surrogatpaar wird dabei nicht getrennt. */
    private fun shorten(text: String): String {
        if (text.length <= MAX_TEXT) return text
        val cut = text.take(MAX_TEXT - 1).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }
        return cut.trimEnd() + "…"
    }

    private val SPACES = Regex(" +")
}

package de.ctreitges.locuscraft.map

import java.io.File

/** Eine Karte (PMTiles) oder ein OpenAndroMaps-Teil im App-Ordner mit den Werten für die Kartenliste. */
data class MapInfo(val file: File, val sizeBytes: Long, val bounds: MapBounds?) {
    /** Anzeigename: Dateiname ohne Endung, Unterstriche als Leerzeichen. */
    val title: String get() = file.name.substringBeforeLast('.').replace('_', ' ')
}

/** Kartendateien im App-Ordner: Namen prüfen, Karten auflisten und die aktive Karte finden. */
object MapFiles {
    const val EXTENSION = ".pmtiles"
    const val OAM_EXTENSION = ".map"
    const val PART_EXTENSION = ".part"

    /** Gespeicherte Wahl für die zusammengesetzte OpenAndroMaps-Karte (kein Dateiname: der endet auf .pmtiles). */
    const val OAM_CHOICE = "@openandromaps"

    /** Anhängsel der OpenAndroMaps-Dateinamen („Germany-North_oam.osm.map“), fällt beim Import weg. */
    private val OAM_SUFFIX = Regex("""_oam\.osm$""", RegexOption.IGNORE_CASE)
    private val UNSAFE_CHARS = Regex("[^A-Za-z0-9._-]")

    private val UMLAUTS = mapOf('ä' to "ae", 'ö' to "oe", 'ü' to "ue", 'Ä' to "Ae", 'Ö' to "Oe", 'Ü' to "Ue", 'ß' to "ss")

    /**
     * Sicherer Dateiname für eine gewählte Datei, oder null, wenn es keine .pmtiles-Datei ist. Umlaute werden
     * umschrieben („Südeifel“ → „Suedeifel“), übrige Sonderzeichen zu „_“. Gleicher Name = neue Fassung derselben Karte.
     */
    fun targetName(displayName: String?): String? {
        val name = displayName?.substringAfterLast('/')?.trim() ?: return null
        if (!name.endsWith(EXTENSION, ignoreCase = true) || name.length <= EXTENSION.length) return null
        return transliterate(name).replace(UNSAFE_CHARS, "_")
    }

    /** Name einer geteilten Datei, deren Kopf schon als PMTiles erkannt ist (fehlende Endung, kein Name). */
    fun sharedMapName(displayName: String?): String {
        val name = displayName?.substringAfterLast('/')?.trim().orEmpty().ifEmpty { SHARED_FALLBACK }
        return if (name.endsWith(EXTENSION, ignoreCase = true) && name.length > EXTENSION.length) name else name + EXTENSION
    }

    private const val SHARED_FALLBACK = "Karte"

    /**
     * Sicherer Name für einen OpenAndroMaps-Teil aus dem Namen in der ZIP bzw. der gewählten Datei, oder null ohne
     * `.map`-Endung. Nur der letzte Pfadteil zählt (kein Zip-Slip), „_oam.osm“ fällt weg:
     * „maps/Germany-North_oam.osm.map“ → „Germany-North.map“.
     */
    fun oamTargetName(name: String?): String? {
        val last = name?.replace('\\', '/')?.substringAfterLast('/')?.trim() ?: return null
        if (!last.endsWith(OAM_EXTENSION, ignoreCase = true)) return null
        val base = last.dropLast(OAM_EXTENSION.length).replace(OAM_SUFFIX, "")
        val safe = transliterate(base).replace(UNSAFE_CHARS, "_").trim('.', '_')
        return if (safe.isEmpty()) null else safe + OAM_EXTENSION
    }

    /** OpenAndroMaps-Teile im Ordner [dir], nach Namen sortiert; Gebiet aus dem Mapsforge-Kopf. */
    fun oamParts(dir: File): List<MapInfo> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(OAM_EXTENSION, ignoreCase = true) }.orEmpty()
            .sortedBy { it.name.lowercase() }
            .map { f ->
                val bounds = runCatching { f.inputStream().use { MapsforgeHeader.readBounds(it.readNBytes(MapsforgeHeader.SIZE)) } }.getOrNull()
                MapInfo(f, f.length(), bounds)
            }

    /**
     * Die aktive Karte aus der gespeicherten Wahl [chosen]: OpenAndroMaps ([OAM_CHOICE]), solange es Teile gibt, sonst
     * die gewählte PMTiles-Karte, sonst die neueste PMTiles-Karte, sonst OpenAndroMaps; null ohne jede Karte.
     */
    fun activeSource(pmtilesDir: File, oamParts: List<MapInfo>, theme: File?, chosen: String?, look: MapLook = MapLook()): MapSource? {
        val oam = if (oamParts.isEmpty()) null else MapSource.OpenAndroMaps(oamParts, theme, look)
        if (chosen == OAM_CHOICE && oam != null) return oam
        val file = active(pmtilesDir, chosen) ?: return oam
        return MapSource.Pmtiles(file, pmtilesBounds(file))
    }

    /** Gebiet einer PMTiles-Karte aus ihrem Kopf, null wenn er nicht lesbar ist. */
    fun pmtilesBounds(file: File): MapBounds? =
        runCatching { file.inputStream().use { PmtilesHeader.readBounds(it.readNBytes(PmtilesHeader.SIZE)) } }.getOrNull()

    /** Umlaute für Dateinamen umschreiben („Südeifel“ → „Suedeifel“); auch für Exportdateien. */
    fun transliterate(name: String): String = name.map { UMLAUTS[it] ?: it.toString() }.joinToString("")

    private fun mapFiles(dir: File): List<File> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(EXTENSION, ignoreCase = true) }?.toList().orEmpty()

    /** Die zuletzt hinzugefügte Karte im Ordner, oder null, wenn keine da ist. */
    fun newest(dir: File): File? = mapFiles(dir).maxByOrNull { it.lastModified() }

    /**
     * Die aktive Karte: die gespeicherte Wahl [chosenName], solange es die Datei noch gibt; sonst die neueste Karte
     * (erster Start, alte Installation ohne gespeicherte Wahl).
     */
    fun active(dir: File, chosenName: String?): File? =
        mapFiles(dir).firstOrNull { it.name == chosenName } ?: newest(dir)

    /** Alle Karten nach Namen sortiert; Gebiet aus dem Dateikopf (null, wenn der Kopf nicht lesbar ist). */
    fun list(dir: File): List<MapInfo> = mapFiles(dir).sortedBy { it.name.lowercase() }.map { f ->
        MapInfo(f, f.length(), pmtilesBounds(f))
    }

    /**
     * Zwischendateien und -ordner abgebrochener Importe löschen (nur beim Start aufrufen, wenn kein Import läuft).
     * Ordner auf `.part` entstehen beim Entpacken eines Stils.
     */
    fun removeLeftovers(dir: File) {
        dir.listFiles { f -> f.name.endsWith(PART_EXTENSION) }?.forEach { if (it.isDirectory) it.deleteRecursively() else it.delete() }
    }
}

package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.map.MapFiles
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.map.PmtilesHeader
import de.ctreitges.locuscraft.track.GeoPoint
import java.io.File
import java.io.IOException

/** Eine Kartendatei auf dem Handy, soweit der Stand der Karte davon abhängt. */
class PhoneMap internal constructor(
    val fileName: String,
    /** Gespeicherte Wahl, die sie zeigt: alle `.map`-Dateien zusammen sind eine Karte, jede PMTiles-Datei eine eigene. */
    val choice: String,
    /** Tag der Herstellung in Millisekunden seit 1970; 0 = unbekannt. */
    internal val madeMs: Long,
    val isBroken: Boolean,
    private val hasData: (GeoPoint) -> Boolean,
) {
    /** Welcher der drei Deutschland-Teile sie ist, sonst null. */
    internal val part: MapPart? = MapPart.ofFile(fileName)

    /** Eine kaputte Karte zeigt nichts. */
    internal fun shows(point: GeoPoint) = !isBroken && hasData(point)
}

/** Alle Karten auf dem Handy; [shown] = die Wahl der Karte, die gerade gezeigt wird (null ohne Karte). */
class PhoneMaps internal constructor(internal val files: List<PhoneMap>, internal val shown: String?) {
    /** Dateinamen der kaputten Karten, für die Kartenliste. */
    val broken: List<String> get() = files.filter { it.isBroken }.map { it.fileName }

    companion object {
        /** PMTiles gilt erst ab dieser Zoomstufe als Wanderkarte, eine Weltübersicht nicht. */
        private const val PMTILES_MIN_ZOOM = 12
        private const val PMTILES_MAX_ZOOM_AT = 101

        /**
         * Die Karten aus [pmtilesDir] und [oamDir] (`MapDirs`), [chosen] = gespeicherte Wahl. Liest je Datei nur den Kopf;
         * nicht auf dem Haupt-Thread aufrufen.
         */
        fun read(pmtilesDir: File, oamDir: File, chosen: String?): PhoneMaps {
            val oam = MapFiles.oamParts(oamDir)
            val shown = when (val source = MapFiles.activeSource(pmtilesDir, oam, theme = null, chosen)) {
                is MapSource.OpenAndroMaps -> MapFiles.OAM_CHOICE
                is MapSource.Pmtiles -> source.name
                null -> null
            }
            return PhoneMaps(oam.map { openAndroMap(it.file) } + MapFiles.list(pmtilesDir).map { pmtiles(it.file) }, shown)
        }

        private fun openAndroMap(file: File): PhoneMap {
            val index = MapsforgeIndex.read(file)
            return PhoneMap(file.name, MapFiles.OAM_CHOICE, index?.madeMs ?: 0, isBroken = index == null) { index?.hasData(it) == true }
        }

        private fun pmtiles(file: File): PhoneMap {
            val head = try {
                file.inputStream().use { it.readNBytes(PmtilesHeader.SIZE) }
            } catch (_: IOException) {
                ByteArray(0)
            }
            val bounds = PmtilesHeader.readBounds(head)
            val declared = PmtilesHeader.declaredBytes(head)
            val isBroken = bounds == null || declared == null || file.length() < declared
            return PhoneMap(file.name, file.name, madeMs = 0, isBroken) { head[PMTILES_MAX_ZOOM_AT] >= PMTILES_MIN_ZOOM && bounds!!.contains(it) }
        }
    }
}

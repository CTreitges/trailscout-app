package de.ctreitges.locuscraft.routing.files

import de.ctreitges.locuscraft.routing.TileArea
import de.ctreitges.locuscraft.routing.TileName
import java.io.File
import kotlin.math.abs

/** Zeile der Liste „Routing-Daten“: Kachel, Gebiet und Größe; [sizeBytes] ist `null`, solange sie nicht geladen ist. */
data class TileEntry(val name: String, val area: TileArea, val sizeBytes: Long?) {
    val loaded: Boolean get() = sizeBytes != null
}

/** Routingkacheln im App-Ordner: geladene finden, Liste bauen, Reste abgebrochener Downloads löschen. */
object RoutingTiles {
    /** Geladene Kacheln (Name → Größe); nur Dateien mit gültigem Kachelnamen zählen. */
    fun loaded(dir: File): Map<String, Long> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(TileDownloader.SUFFIX) }.orEmpty()
            .mapNotNull { f -> f.name.removeSuffix(TileDownloader.SUFFIX).takeIf(TileName::isValid)?.let { it to f.length() } }
            .toMap()

    /**
     * Liste für die Einstellungen: zuerst die gewünschten Kacheln ([wanted], z. B. das Gebiet der aktiven Karte) in
     * ihrer Reihenfolge, dann die gerade ladende ([downloading], damit Fortschritt und Abbrechen sichtbar bleiben, auch
     * wenn die Karte gewechselt wurde), danach weitere geladene nach Namen. Ungültige Namen fallen weg.
     */
    fun entries(loaded: Map<String, Long>, wanted: List<String>, downloading: String? = null): List<TileEntry> =
        (wanted + listOfNotNull(downloading) + loaded.keys.sorted()).distinct().mapNotNull { name ->
            TileName.area(name)?.let { TileEntry(name, it, loaded[name]) }
        }

    /** Zwischendateien abgebrochener Downloads löschen (nur aufrufen, wenn kein Download läuft). */
    fun removeLeftovers(dir: File) {
        dir.listFiles { f -> f.isFile && f.name.endsWith(TileDownloader.PART_SUFFIX) }?.forEach { it.delete() }
    }

    /**
     * Gradspanne einer Kachelseite ohne Vorzeichen, kleinere Zahl zuerst: Süden −35 → (30, 35), Westen −5 → (0, 5).
     * Die Richtung (Nord/Süd, Ost/West) setzt die Oberfläche aus `strings.xml` davor.
     */
    fun span(start: Int): Pair<Int, Int> = listOf(abs(start), abs(start + 5)).sorted().let { it[0] to it[1] }
}

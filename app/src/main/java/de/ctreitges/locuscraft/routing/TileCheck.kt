package de.ctreitges.locuscraft.routing

import btools.codec.DataBuffers
import btools.mapaccess.OsmFile
import btools.mapaccess.PhysicalFile
import java.io.File

/**
 * Findet kaputte Kacheln, zu denen die Engine kein Gebiet nennt: [opens] öffnet sie wie die Engine („file of size … too
 * short“, „top index checksum error“, „sub index checksum error“), [isDamagedInside] liest auch den Inhalt.
 * Quelle: BRouter 1.7.10, `NodesCache.fileForSegment`, `PhysicalFile.checkFileIntegrity` und `OsmFile.createMicroCache`.
 */
internal object TileCheck {
    private const val FIELDS_PER_SIDE = 5

    /** Nicht nach der Fassung fragen: Bei falscher Fassung nennt die Engine das Gebiet selbst. */
    private const val ANY_VERSION = -1

    /** So meldet `OsmFile.createMicroCache` einen beschädigten Inhalt („checkum“ ist ein Tippfehler in BRouter). */
    private val CONTENT_MESSAGES = listOf("checkum error", "old, unsupported data-format")

    /** Die Engine hatte die Datei schon offen, als sie [message] meldete: Der Schaden liegt im Inhalt. */
    fun isAboutContent(message: String): Boolean = CONTENT_MESSAGES.any { it in message }

    /**
     * `false`, wenn die Engine [file] nicht öffnen kann. Liest Anfang, Ende und die 25 Verzeichnisse, nicht den Inhalt.
     * Blockiert; nur im Hintergrund aufrufen. Scheitert schon Anfang oder Ende, gibt BRouter die offene Datei nicht
     * heraus; sie schließt sich dann beim Aufräumen des Speichers, wie nach jeder Berechnung mit so einer Datei.
     */
    fun opens(file: File): Boolean = visit(file) { _, _, _ -> }

    /**
     * `true`, wenn sich [file] öffnen lässt, aber ein Stück darin beschädigt ist. Liest bis zum ersten Schaden, bei einer
     * heilen Datei alles (bis 263 MB, auf dem Server 0,7 bis 1,5 s), und fragt vor jedem Stück [isCancelled]: Dann hört es
     * mit `false` auf. Darum nicht `checkFileIntegrity`, das liest immer zu Ende. Blockiert; nur im Hintergrund aufrufen.
     */
    fun isDamagedInside(file: File, isCancelled: () -> Boolean): Boolean {
        visit(file) { opened, field, buffers ->
            if (field.hasData()) for (lat in 0 until opened.divisor) for (lon in 0 until opened.divisor) { // in der Reihenfolge der Datei
                if (isCancelled()) return false
                if (!isSound(field, field.lonDegree * opened.divisor + lon, field.latDegree * opened.divisor + lat, buffers)) return true
            }
        }
        return false
    }

    /** Vergleicht die Prüfsumme eines Stücks, ohne es zu entpacken. */
    private fun isSound(field: OsmFile, lon: Int, lat: Int, buffers: DataBuffers): Boolean = try {
        field.createMicroCache(lon, lat, buffers, null, null, false, null)
        true
    } catch (_: Exception) {
        false
    }

    /** Öffnet [file] und gibt jedes der 25 Felder an [onField]; `false`, wenn sie sich nicht öffnen lässt. Schließt sie immer. */
    private inline fun visit(file: File, onField: (PhysicalFile, OsmFile, DataBuffers) -> Unit): Boolean = try {
        val buffers = DataBuffers()
        val opened = PhysicalFile(file, buffers, ANY_VERSION, ANY_VERSION)
        try {
            for (lon in 0 until FIELDS_PER_SIDE) for (lat in 0 until FIELDS_PER_SIDE) onField(opened, OsmFile(opened, lon, lat, buffers), buffers)
        } finally {
            opened.close()
        }
        true
    } catch (_: Exception) { // IOException der Engine, bei unsinnigem Inhalt auch andere
        false
    }
}

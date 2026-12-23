package de.ctreitges.locuscraft.routing

import btools.codec.DataBuffers
import btools.mapaccess.OsmFile
import btools.mapaccess.PhysicalFile
import java.io.File

/**
 * Findet kaputte Kacheln, zu denen die Engine kein Gebiet nennt („file of size … too short“, „top index checksum
 * error“, „sub index checksum error“), indem es sie öffnet wie die Engine.
 * Quelle: BRouter 1.7.10, `NodesCache.fileForSegment` und `PhysicalFile.checkFileIntegrity`.
 */
internal object TileCheck {
    private const val FIELDS_PER_SIDE = 5

    /** Nicht nach der Fassung fragen: Bei falscher Fassung nennt die Engine das Gebiet selbst. */
    private const val ANY_VERSION = -1

    /**
     * `false`, wenn die Engine [file] nicht öffnen kann. Liest Anfang, Ende und die 25 Verzeichnisse, nicht den Inhalt.
     * Blockiert; nur im Hintergrund aufrufen. Scheitert schon Anfang oder Ende, gibt BRouter die offene Datei nicht
     * heraus; sie schließt sich dann beim Aufräumen des Speichers, wie nach jeder Berechnung mit so einer Datei.
     */
    fun opens(file: File): Boolean = try {
        val buffers = DataBuffers()
        val opened = PhysicalFile(file, buffers, ANY_VERSION, ANY_VERSION)
        try {
            for (lon in 0 until FIELDS_PER_SIDE) for (lat in 0 until FIELDS_PER_SIDE) OsmFile(opened, lon, lat, buffers)
        } finally {
            opened.close()
        }
        true
    } catch (_: Exception) { // IOException der Engine, bei unsinnigem Inhalt auch andere
        false
    }
}

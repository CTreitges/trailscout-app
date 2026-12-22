package de.ctreitges.locuscraft.elevation

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.math.floor

/**
 * Liest die Höhe eines Orts aus den geladenen Höhengebieten in [demDir], ohne Netz. Die vier Messwerte um den Punkt
 * werden nach Entfernung gemittelt (bilinear). Blockiert kurz (Dateizugriff); im Hintergrund aufrufen.
 *
 * Format: 3601 × 3601 Werte, 16 Bit mit Vorzeichen, höchstes Byte zuerst, Meter über dem Meer (EGM96); erste Zeile =
 * Nordrand, erste Spalte = Westrand; −32768 = Lücke. Quelle: https://github.com/tilezen/joerd/blob/master/docs/formats.md
 * („Skadi“, gelesen 22.12.2026).
 */
class HgtReader(private val demDir: File) {
    /**
     * Höhe in Metern oder `null`, wenn das Gebiet nicht geladen ist, die Datei beschädigt ist oder dort eine Lücke liegt.
     * Lücken unter den vier Nachbarn zählen nicht mit. Auf der Grenze zweier Gebiete reicht eines davon.
     */
    fun elevationAt(lat: Double, lon: Double): Double? {
        if (!DemTile.isOnEarth(lat, lon)) return null
        for (south in cornersFor(lat, -90, 89)) {
            for (west in cornersFor(lon, -180, 179)) {
                read(DemArea(south, west), lat, lon)?.let { return it }
            }
        }
        return null
    }

    /** Gebiete, die den Wert enthalten: eines, auf der Gradlinie auch das davor (gemeinsamer Rand). */
    private fun cornersFor(value: Double, min: Int, max: Int): List<Int> {
        val corner = floor(value).toInt()
        val onLine = value == corner.toDouble()
        return (if (onLine) listOf(corner, corner - 1) else listOf(corner)).filter { it in min..max }
    }

    private fun read(area: DemArea, lat: Double, lon: Double): Double? {
        val file = File(demDir, DemTile.name(area) + DemTile.SUFFIX)
        if (file.length() != DemTile.HGT_BYTES) return null // fehlt (0) oder beschädigt
        val last = DemTile.SAMPLES - 1
        val x = (lon - area.west) * last
        val y = (area.south + 1 - lat) * last
        val col = floor(x).toInt().coerceIn(0, last - 1)
        val row = floor(y).toInt().coerceIn(0, last - 1)
        val fx = x - col
        val fy = y - row
        val square = ByteArray(4)
        var sum = 0.0
        var weights = 0.0
        try {
            RandomAccessFile(file, "r").use { data ->
                for (r in 0..1) {
                    data.seek(((row + r).toLong() * DemTile.SAMPLES + col) * 2)
                    data.readFully(square)
                    for (c in 0..1) {
                        val height = (square[c * 2].toInt() shl 8) or (square[c * 2 + 1].toInt() and 0xFF)
                        val weight = (if (r == 0) 1 - fy else fy) * (if (c == 0) 1 - fx else fx)
                        if (height !in PLAUSIBLE_M || weight <= 0.0) continue
                        sum += weight * height
                        weights += weight
                    }
                }
            }
        } catch (_: IOException) {
            return null // Datei gerade gelöscht oder unlesbar
        }
        return if (weights > 0.0) sum / weights else null
    }

    private companion object {
        /** Totes Meer −430 m, Mount Everest 8849 m; alles andere ist eine Lücke (−32768) oder ein Datenfehler. */
        val PLAUSIBLE_M = -500..9000
    }
}

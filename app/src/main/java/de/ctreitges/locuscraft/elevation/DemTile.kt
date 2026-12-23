package de.ctreitges.locuscraft.elevation

import java.io.File
import kotlin.math.abs
import kotlin.math.floor

/** Südwest-Ecke eines Höhengebiets von 1° × 1° in ganzen Grad; Süden und Westen negativ. */
data class DemArea(val south: Int, val west: Int)

/**
 * Namen der Höhengebiete: Südwest-Ecke in ganzen Grad, z. B. `N50E006` für 50–51° N, 6–7° O. Auch der Dateiname
 * (`N50E006.hgt`), den der Bergschatten von Mapsforge erwartet.
 * Quelle: https://github.com/tilezen/joerd/blob/master/docs/formats.md („Skadi“, gelesen 22.12.2026).
 */
object DemTile {
    const val SUFFIX = ".hgt"
    const val PART_SUFFIX = ".hgt.part"

    /** Werte je Zeile und Spalte: eine Bogensekunde Abstand, der Rand gehört zu beiden Nachbargebieten. */
    const val SAMPLES = 3601

    /** Genaue Größe einer entpackten Datei: 16 Bit je Wert, kein Kopf. */
    const val HGT_BYTES = SAMPLES.toLong() * SAMPLES * 2

    private val pattern = Regex("([NS])(\\d{2})([EW])(\\d{3})")

    fun isValid(name: String): Boolean = area(name) != null

    /** Ecke des Gebiets; `null`, wenn [name] kein Gebiet auf der Erde nennt (auch `S00…` und `…W000`, die es nicht gibt). */
    fun area(name: String): DemArea? {
        val (ns, lat, ew, lon) = pattern.matchEntire(name)?.destructured ?: return null
        val area = DemArea(if (ns == "N") lat.toInt() else -lat.toInt(), if (ew == "E") lon.toInt() else -lon.toInt())
        return area.takeIf { it.south in -90..89 && it.west in -180..179 && name(it) == name }
    }

    fun name(area: DemArea): String {
        val lat = abs(area.south).toString().padStart(2, '0')
        val lon = abs(area.west).toString().padStart(3, '0')
        return (if (area.south < 0) "S" else "N") + lat + (if (area.west < 0) "W" else "E") + lon
    }

    /** Gebiet, in dem ein Punkt liegt. 90° N und 180° O gehören zum letzten Gebiet davor. */
    fun forPoint(lat: Double, lon: Double): String {
        require(isOnEarth(lat, lon)) { "ungültige Koordinaten" }
        return name(DemArea(floor(lat).toInt().coerceAtMost(89), floor(lon).toInt().coerceAtMost(179)))
    }

    internal fun isOnEarth(lat: Double, lon: Double) = lat in -90.0..90.0 && lon in -180.0..180.0 // NaN liegt nie im Bereich

    /** Datei des Gebiets [name] in [dir]. */
    fun file(dir: File, name: String): File = File(dir, name + SUFFIX)

    /** Geladene Gebiete in [dir] nach Namen; nur Dateien mit gültigem Namen und genauer Größe zählen. */
    fun loaded(dir: File): List<String> = names(dir) { it.length() == HGT_BYTES }

    /** Gebiete, deren Datei da ist, aber die falsche Größe hat: kaputt, nicht nur „fehlt“. */
    fun broken(dir: File): List<String> = names(dir) { it.length() != HGT_BYTES }

    private fun names(dir: File, wanted: (File) -> Boolean): List<String> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(SUFFIX) && wanted(f) }.orEmpty()
            .map { it.name.removeSuffix(SUFFIX) }.filter(::isValid).sorted()

    /** Zwischendateien löschen, die ein beendeter App-Prozess zurückließ (nur aufrufen, wenn kein Download läuft). */
    fun removeLeftovers(dir: File) {
        dir.listFiles { f -> f.isFile && f.name.endsWith(PART_SUFFIX) }?.forEach { it.delete() }
    }
}

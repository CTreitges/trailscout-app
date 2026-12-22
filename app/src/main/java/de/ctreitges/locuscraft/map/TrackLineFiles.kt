package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.library.TrackFingerprint
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Fertige Track-Linien als Dateien, damit der App-Start nicht alle Trackpunkte liest
 * (Todo 01a23666-ce34: 100 000 Punkte ≈ 2 s Lesen + 3 s Aufbau im Container): MapLibre legt GeoJSON-Features ab
 * ([read]/[write], Endung `.json`), Mapsforge Linien in Weltkoordinaten ([readBytes]/[writeBytes], Endung `.bin`,
 * Teil 5 — Kaltstart auf OpenAndroMaps). Je Kartenmotor ein eigener Ordner.
 * Der Dateiname enthält den [TrackFingerprint] (Zahl der Punkte, letzte Punkt-Id): ändern sich die Punkte eines Tracks
 * (z. B. nach dem Einspielen einer Sicherung), passt der Name nicht mehr und die Linie wird neu gebaut. Abgeleitete
 * Daten, deshalb im cacheDir: löscht Android sie, baut die App sie beim nächsten Start neu.
 */
class TrackLineFiles(private val dir: File, private val suffix: String = ".json") {
    private fun file(fp: TrackFingerprint) = File(dir, "${fp.trackId}-${fp.points}-${fp.lastPointId}$suffix")

    /**
     * GeoJSON-Feature oder null, wenn die Datei fehlt, nicht lesbar oder abgeschnitten ist (Stromausfall ohne fsync,
     * Todo 01a24412): dann baut der Aufrufer die Linie aus den Punkten neu und überschreibt die Datei.
     */
    fun read(fp: TrackFingerprint): String? = readBytes(fp)?.toString(Charsets.UTF_8)?.takeIf(::isWholeObject)

    /**
     * Ein Feature beginnt mit `{`, endet mit `}` und schließt jede Klammer (Koordinaten enthalten keine); Nullbytes
     * stehen dort, wo nach einem Stromausfall Seiten fehlen.
     */
    private fun isWholeObject(json: String) =
        json.startsWith("{") && json.endsWith("}") && '\u0000' !in json &&
            json.count { it == '{' } == json.count { it == '}' }

    fun write(fp: TrackFingerprint, feature: String) = writeBytes(fp, feature.toByteArray(Charsets.UTF_8))

    /** Bytes oder null bei fehlender oder nicht lesbarer Datei; den Inhalt prüft der Aufrufer (LineShape.fromBytes). */
    fun readBytes(fp: TrackFingerprint): ByteArray? =
        try {
            file(fp).takeIf { it.isFile }?.readBytes()
        } catch (e: IOException) {
            null
        }

    /**
     * Erst in eine Hilfsdatei, auf den Datenträger zwingen (fsync), dann umbenennen: weder ein abgebrochenes Schreiben
     * noch ein Stromausfall hinterlässt eine halbe Linie unter gültigem Namen. Scheitert das Schreiben (Speicher voll,
     * Ordner nicht anlegbar), bleibt es bei der Linie im Speicher — die Datei ist nur ein Cache.
     */
    fun writeBytes(fp: TrackFingerprint, bytes: ByteArray) {
        val tmp = File(dir, file(fp).name + ".tmp")
        try {
            dir.mkdirs()
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (!tmp.renameTo(file(fp))) tmp.delete()
        } catch (e: IOException) {
            tmp.delete()
        }
    }

    /** Dateien gelöschter oder geänderter Tracks entfernen; [current] = alle Tracks mit Punkten. */
    fun keepOnly(current: Collection<TrackFingerprint>) {
        val names = current.mapTo(HashSet()) { file(it).name }
        dir.listFiles()?.filter { it.name !in names }?.forEach { it.delete() }
    }
}

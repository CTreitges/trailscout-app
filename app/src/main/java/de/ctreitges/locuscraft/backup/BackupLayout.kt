package de.ctreitges.locuscraft.backup

import de.ctreitges.locuscraft.io.GeoLibrary
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Eine GPX-Datei der Sicherung: ein gespeicherter Track oder alle Punkte eines Ordners. */
sealed interface GpxEntry {
    val path: String

    data class Track(override val path: String, val track: TrackEntity) : GpxEntry

    data class Points(override val path: String, val folderName: String, val points: List<PointEntity>) : GpxEntry
}

/**
 * Aufbau der Sicherungs-ZIP (ohne Android, per Unit-Test prüfbar):
 * - `locuscraft.db`: konsistenter Abzug der ganzen Datenbank (auch Ordner, Sichtbarkeit, laufende Aufzeichnung),
 * - `gpx/<Ordner>/<Track>.gpx` je gespeichertem Track und `gpx/<Ordner>/Punkte.gpx` je Ordner mit Punkten
 *   (lesbar in jeder Karten-App, auch ohne TrailScout),
 * - `photos/pt-….jpg`: Fotos der Punkte (F25), aus den Punkte-GPX per `<link>` verlinkt,
 * - `info.txt` mit Mengen und Version, `SHA256SUMS` (Format von `sha256sum -c`) über alle anderen Dateien.
 *
 * Pfade sind sicher (nur A–Z, 0–9, `_`, `-`) und eindeutig, auch ohne Groß-/Kleinschreibung (Entpacken unter
 * Windows); Doppelte bekommen `_2`, `_3` ….
 */
object BackupLayout {
    const val DB_ENTRY = BackupFormat.DB_ENTRY
    const val INFO_ENTRY = BackupFormat.INFO_ENTRY
    const val SUMS_ENTRY = BackupFormat.SUMS_ENTRY
    const val FORMAT = BackupFormat.FORMAT
    private const val GPX_DIR = "gpx"
    private const val NO_FOLDER = "Ohne_Ordner"
    private const val POINTS_FILE = "Punkte"
    private const val PART_SUFFIX = ".part"
    private const val PHOTO_DIR = BackupFormat.PHOTO_DIR

    /** Foto eines Punkts in der ZIP (F25): `photos/pt-….jpg`, nur eigene Namen (PhotoRules). */
    fun photoEntry(name: String): String = "$PHOTO_DIR/$name"

    /** Verweis aus einer Punkte-GPX (`gpx/<Ordner>/Punkte.gpx`) auf ihr Foto in der ZIP. */
    fun photoLink(name: String): String = "../../$PHOTO_DIR/$name"

    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")

    /** „TrailScout-Sicherung-2026-12-02_071512.zip“ — Zeitstempel bis zur Sekunde, damit nichts überschrieben wird. */
    fun fileName(nowMillis: Long, zone: ZoneId): String =
        "TrailScout-Sicherung-${STAMP.format(Instant.ofEpochMilli(nowMillis).atZone(zone))}.zip"

    /** Name während des Schreibens; erst die fertige, geprüfte Datei bekommt den endgültigen Namen. */
    fun partName(fileName: String): String = fileName + PART_SUFFIX

    /**
     * GPX-Dateien in der Reihenfolge der Bibliothek ([Library.groups]): je Ordner erst die Punkte, dann die Tracks;
     * zuletzt alles ohne Ordner (auch mit verwaister Ordner-Id). Leere Ordner bekommen keine Datei (sie stehen im
     * Datenbank-Abzug).
     */
    fun entries(folders: List<FolderEntity>, tracks: List<TrackEntity>, points: List<PointEntity>): List<GpxEntry> {
        val dirs = Unique()
        val result = mutableListOf<GpxEntry>()
        for (group in Library.groups(folders, tracks, points)) {
            if (group.isEmpty) continue
            val folderName = group.folder?.name
            val dir = "$GPX_DIR/" + dirs.take(folderName?.let { GeoLibrary.safeBase(it, "Ordner") } ?: NO_FOLDER)
            val files = Unique()
            if (group.points.isNotEmpty()) {
                result += GpxEntry.Points("$dir/${files.take(POINTS_FILE)}.gpx", folderName ?: NO_FOLDER, group.points)
            }
            for (track in group.tracks) {
                result += GpxEntry.Track("$dir/${files.take(GeoLibrary.safeBase(track.name, "Track"))}.gpx", track)
            }
        }
        return result
    }

    /** Mengen der Sicherung für `info.txt` und die Meldung. */
    data class Counts(val tracks: Int, val trackPoints: Int, val points: Int, val folders: Int)

    /** `info.txt`: Schlüssel=Wert je Zeile, für Menschen lesbar und für das Einspielen auswertbar ([RestoreZip]). */
    fun info(createdMillis: Long, appVersion: String, schemaVersion: Int, counts: Counts): String = buildString {
        append("format=$FORMAT\n")
        append("created=${Instant.ofEpochMilli(createdMillis)}\n")
        append("app_version=$appVersion\n")
        append("db_file=$DB_ENTRY\n")
        append("db_schema=$schemaVersion\n")
        append("tracks=${counts.tracks}\n")
        append("track_points=${counts.trackPoints}\n")
        append("points=${counts.points}\n")
        append("folders=${counts.folders}\n")
    }

    /** Vergibt Namen einmalig; Vergleich ohne Groß-/Kleinschreibung. */
    private class Unique {
        private val used = mutableSetOf<String>()

        fun take(base: String): String {
            var name = base
            var n = 1
            while (!used.add(name.lowercase())) name = "${base}_${++n}"
            return name
        }
    }
}

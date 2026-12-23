package de.ctreitges.locuscraft.library

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import de.ctreitges.locuscraft.backup.LibraryStock
import de.ctreitges.locuscraft.backup.RestoreException
import de.ctreitges.locuscraft.backup.RestorePlanner
import de.ctreitges.locuscraft.backup.RestorePreview
import de.ctreitges.locuscraft.backup.RestoreRules
import de.ctreitges.locuscraft.backup.StockTrack
import de.ctreitges.locuscraft.io.ImportCounts
import de.ctreitges.locuscraft.io.ImportPlan
import kotlinx.coroutines.flow.Flow

/**
 * Bibliothek: Ordner, gespeicherte Tracks, eigene Punkte, Sichtbarkeit und Löschen.
 * Sichtbar auf der Karte = Objekt sichtbar UND (ohne Ordner ODER Ordner sichtbar), siehe [Library.shownOnMap].
 * Ein Track, dessen Ordner es nicht mehr gibt, gilt als „ohne Ordner“ (COALESCE), damit nichts unsichtbar verwaist.
 * Gelöscht werden aus der Bibliothek nur gespeicherte Tracks (state = 'SAVED'), nie die laufende Aufzeichnung.
 */
// Context7: Room 3.0 — DAO als abstrakte Klasse, @Transaction an einer open suspend-Funktion mit mehreren Schritten.
@Dao
abstract class LibraryDao {
    @Query("SELECT * FROM folder ORDER BY name COLLATE NOCASE")
    abstract fun observeFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM track WHERE state = 'SAVED' ORDER BY startedAtMillis DESC")
    abstract fun observeSavedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM point ORDER BY name COLLATE NOCASE")
    abstract fun observePoints(): Flow<List<PointEntity>>

    @Query(
        "SELECT p.* FROM point p LEFT JOIN folder f ON f.id = p.folderId " +
            "WHERE p.visible = 1 AND COALESCE(f.visible, 1) = 1 ORDER BY p.id",
    )
    abstract fun observeMapPoints(): Flow<List<PointEntity>>

    @Query(
        "SELECT t.id FROM track t LEFT JOIN folder f ON f.id = t.folderId " +
            "WHERE t.state = 'SAVED' AND t.visible = 1 AND COALESCE(f.visible, 1) = 1 ORDER BY t.id",
    )
    abstract fun observeMapTrackIds(): Flow<List<Long>>

    /** Höchstens [MAX_IDS_PER_QUERY] Ids je Aufruf (SQLite-Grenze für Parameter). */
    @Query("SELECT * FROM track_point WHERE trackId IN (:trackIds) ORDER BY trackId, id")
    abstract suspend fun pointsOf(trackIds: List<Long>): List<TrackPointEntity>

    @Query("SELECT * FROM track_point WHERE trackId = :trackId ORDER BY id")
    abstract suspend fun trackPoints(trackId: Long): List<TrackPointEntity>

    /** Fingerabdruck je Track mit Punkten (über den Index auf trackId, ohne die Punkte zu laden). */
    @Query("SELECT trackId, COUNT(*) AS points, MAX(id) AS lastPointId FROM track_point GROUP BY trackId")
    abstract suspend fun trackFingerprints(): List<TrackFingerprint>

    @Query("UPDATE folder SET visible = :visible WHERE id = :folderId")
    abstract suspend fun setFolderVisible(folderId: Long, visible: Boolean)

    @Query("UPDATE track SET visible = :visible WHERE id = :trackId")
    abstract suspend fun setTrackVisible(trackId: Long, visible: Boolean)

    @Query("UPDATE point SET visible = :visible WHERE id = :pointId")
    abstract suspend fun setPointVisible(pointId: Long, visible: Boolean)

    @Query("UPDATE folder SET visible = 1 WHERE id = (SELECT folderId FROM track WHERE id = :trackId)")
    abstract suspend fun showFolderOfTrack(trackId: Long)

    /** „Auf der Karte zeigen“: Track und sein Ordner werden sichtbar. */
    @Transaction
    open suspend fun showTrack(trackId: Long) {
        setTrackVisible(trackId, true)
        showFolderOfTrack(trackId)
    }

    @Query("UPDATE folder SET visible = 1 WHERE id = (SELECT folderId FROM point WHERE id = :pointId)")
    abstract suspend fun showFolderOfPoint(pointId: Long)

    /** Wie [showTrack] für einen Punkt; die anderen Punkte des Ordners behalten ihr eigenes Auge. */
    @Transaction
    open suspend fun showPoint(pointId: Long) {
        setPointVisible(pointId, true)
        showFolderOfPoint(pointId)
    }

    @Query("SELECT * FROM point WHERE id = :pointId")
    abstract suspend fun point(pointId: Long): PointEntity?

    @Query("SELECT * FROM folder WHERE id = :folderId")
    abstract suspend fun folder(folderId: Long): FolderEntity?

    @Insert
    abstract suspend fun insertPoint(point: PointEntity): Long

    @Update
    abstract suspend fun updatePoint(point: PointEntity)

    @Query("DELETE FROM point WHERE id = :pointId")
    abstract suspend fun deletePoint(pointId: Long)

    /** Fotos der Punkte eines Ordners: vor dem Löschen des Ordners lesen, danach die Dateien löschen. */
    @Query("SELECT photo FROM point WHERE folderId = :folderId AND photo IS NOT NULL")
    abstract suspend fun photosIn(folderId: Long): List<String>

    /** Alle Fotos, die ein Punkt nennt (Aufräumen verwaister Dateien beim Start, Sicherung). */
    @Query("SELECT photo FROM point WHERE photo IS NOT NULL")
    abstract suspend fun allPhotos(): List<String>

    /** Löscht einen gespeicherten Track samt Trackpunkten (CASCADE); die laufende Aufzeichnung bleibt unberührt. */
    @Query("DELETE FROM track WHERE id = :trackId AND state = 'SAVED'")
    abstract suspend fun deleteSavedTrack(trackId: Long)

    @Query("DELETE FROM track WHERE folderId = :folderId AND state = 'SAVED'")
    abstract suspend fun deleteSavedTracksIn(folderId: Long)

    @Query("DELETE FROM point WHERE folderId = :folderId")
    abstract suspend fun deletePointsIn(folderId: Long)

    @Query("DELETE FROM folder WHERE id = :folderId")
    abstract suspend fun deleteFolderRow(folderId: Long)

    /** Ordner mit allem darin löschen, ganz oder gar nicht: Tracks (samt Trackpunkten), Punkte, Ordner. */
    @Transaction
    open suspend fun deleteFolder(folderId: Long) {
        deleteSavedTracksIn(folderId)
        deletePointsIn(folderId)
        deleteFolderRow(folderId)
    }

    @Query("SELECT id FROM folder WHERE name = :name COLLATE NOCASE ORDER BY id LIMIT 1")
    abstract suspend fun folderId(name: String): Long?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertFolder(folder: FolderEntity): Long

    /**
     * Ordner zum eingegebenen Namen: vorhandenen unabhängig von Groß-/Kleinschreibung wiederverwenden, sonst anlegen.
     * Leerer Name = ohne Ordner (null).
     */
    @Transaction
    open suspend fun folderFor(name: String): Long? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return folderId(trimmed) ?: insertFolder(FolderEntity(name = trimmed))
    }

    @Insert
    abstract suspend fun insertTrack(track: TrackEntity): Long

    @Insert
    abstract suspend fun insertTrackPoints(points: List<TrackPointEntity>)

    @Insert
    abstract suspend fun insertPoints(points: List<PointEntity>)

    /**
     * Datei-Import, ganz oder gar nicht (T8): Ordner suchen bzw. anlegen, dann Tracks samt Trackpunkten und Punkte neu
     * einfügen. Nur Inserts — Vorhandenes wird nie geändert (T9). Ein Fehler rollt alles zurück, auch den neuen Ordner.
     */
    @Transaction
    open suspend fun importAll(plan: ImportPlan): ImportCounts {
        val folderId = folderFor(plan.folderName)
        for (t in plan.tracks) {
            val trackId = insertTrack(t.track.copy(id = 0, folderId = folderId))
            insertTrackPoints(t.points.map { it.copy(id = 0, trackId = trackId) })
        }
        insertPoints(plan.points.map { it.copy(folderId = folderId) })
        return ImportCounts(plan.tracks.size, plan.tracks.sumOf { it.points.size }, plan.points.size)
    }

    /**
     * Geplante Route speichern, ganz oder gar nicht: Ordner suchen bzw. anlegen, Track und Linienpunkte einfügen.
     * Nur Inserts — Vorhandenes bleibt unverändert. Liefert die Id des neuen Tracks.
     */
    @Transaction
    open suspend fun saveRoute(folderName: String, track: TrackEntity, points: List<TrackPointEntity>): Long {
        val trackId = insertTrack(track.copy(id = 0, folderId = folderFor(folderName)))
        insertTrackPoints(points.map { it.copy(id = 0, trackId = trackId) })
        return trackId
    }

    // Context7: Room „Accessing data“ — UPDATE per @Query, Rückgabe Int = Zahl der geänderten Zeilen.
    @Query(
        "UPDATE track SET name = :name, description = :description, activity = :activity, folderId = :folderId " +
            "WHERE id = :trackId AND state = 'SAVED'",
    )
    abstract suspend fun updateTrackDetails(trackId: Long, name: String, description: String, activity: String, folderId: Long?): Int

    /**
     * Track bearbeiten (F29): nur Name, Beschreibung, Aktivität und Ordner dieses einen gespeicherten Tracks;
     * Trackpunkte, Sichtbarkeit, Zeiten und alles andere bleiben. Ein neuer Ordnername legt den Ordner an, der alte
     * Ordner bleibt (auch leer). Leerer Name behält den alten. Gibt es den Track nicht (mehr), ändert sich nichts.
     */
    @Transaction
    open suspend fun editTrack(trackId: Long, name: String, description: String, activity: TrackActivity, folderName: String): Boolean {
        val track = track(trackId)?.takeIf { it.state == TrackState.SAVED } ?: return false
        val folderId = folderFor(folderName)
        val newName = name.trim().ifEmpty { track.name }
        return updateTrackDetails(trackId, newName, description.trim(), activity.name, folderId) == 1
    }

    // Context7: Room „Query“ — INSERT … SELECT als @Query; kopiert die Trackpunkte in der Datenbank, in gleicher Reihenfolge.
    @Query(
        "INSERT INTO track_point (trackId, lat, lon, timeMillis, altitudeM, segment) " +
            "SELECT :toTrackId, lat, lon, timeMillis, altitudeM, segment FROM track_point WHERE trackId = :fromTrackId ORDER BY id",
    )
    abstract suspend fun copyTrackPoints(fromTrackId: Long, toTrackId: Long)

    /**
     * Gespeicherten Track kopieren, ganz oder gar nicht: neuer Track mit [name], sonst gleichen Angaben (Ordner,
     * Aktivität, Sichtbarkeit, Zeiten, Planwerte), und allen Trackpunkten. Das Original bleibt unverändert.
     * Liefert die Id der Kopie bzw. null, wenn es den Track nicht (mehr) gibt.
     */
    @Transaction
    open suspend fun copyTrack(trackId: Long, name: String): Long? {
        val track = track(trackId)?.takeIf { it.state == TrackState.SAVED } ?: return null
        val copyId = insertTrack(track.copy(id = 0, name = name))
        copyTrackPoints(trackId, copyId)
        return copyId
    }

    /** Für den Export eines Ordners (null = „ohne Ordner“, wie in der Bibliothek auch bei verwaister Ordner-Id). */
    @Query(
        "SELECT t.* FROM track t LEFT JOIN folder f ON f.id = t.folderId " +
            "WHERE t.state = 'SAVED' AND ((:folderId IS NULL AND f.id IS NULL) OR t.folderId = :folderId) ORDER BY t.startedAtMillis",
    )
    abstract suspend fun savedTracksIn(folderId: Long?): List<TrackEntity>

    @Query(
        "SELECT p.* FROM point p LEFT JOIN folder f ON f.id = p.folderId " +
            "WHERE (:folderId IS NULL AND f.id IS NULL) OR p.folderId = :folderId ORDER BY p.name COLLATE NOCASE",
    )
    abstract suspend fun pointsIn(folderId: Long?): List<PointEntity>

    @Query("SELECT * FROM track WHERE id = :trackId")
    abstract suspend fun track(trackId: Long): TrackEntity?

    /**
     * Zuletzt gespeicherte eigene Aufzeichnung (Vorbelegung des Ordners beim Speichern). Nur Aufzeichnungen haben
     * Bewegungszeit (activeMillis > 0); übernommene Dateien zählen nicht.
     */
    @Query("SELECT * FROM track WHERE state = 'SAVED' AND activeMillis > 0 ORDER BY id DESC LIMIT 1")
    abstract fun observeLastRecordedTrack(): Flow<TrackEntity?>

    // --- Sicherung einspielen (TF-RESTORE): einmaliges Lesen ohne Flow, auch innerhalb der Transaktion. ---

    @Query("SELECT * FROM folder ORDER BY id")
    abstract suspend fun allFolders(): List<FolderEntity>

    @Query("SELECT * FROM track WHERE state = 'SAVED' ORDER BY id")
    abstract suspend fun allSavedTracks(): List<TrackEntity>

    @Query("SELECT * FROM point ORDER BY id")
    abstract suspend fun allPoints(): List<PointEntity>

    /** Bestand für den Vergleich mit einer Sicherung; Trackpunkte nur gezählt. */
    @Transaction
    open suspend fun stock(): LibraryStock {
        val counts = trackFingerprints().associate { it.trackId to it.points }
        return LibraryStock(allFolders(), allSavedTracks().map { StockTrack(it, counts[it.id] ?: 0) }, allPoints())
    }

    /**
     * Sicherung ergänzen, ganz oder gar nicht: Der Plan entsteht hier noch einmal aus dem jetzigen Bestand (seit der
     * Vorschau kann sich etwas geändert haben). Nur Inserts, neue Ids — Vorhandenes wird nie ersetzt oder gelöscht.
     * [pointsAfter] liefert die nächsten Trackpunkte eines Tracks der Sicherung nach einer Punkt-Id (leer = fertig);
     * passen sie nicht zur Vorschau, wirft RestoreRules.copyPages und alles wird zurückgerollt.
     * [takePhoto] übernimmt ein Foto und liefert seinen neuen Namen (null = nicht in der Sicherung).
     */
    @Transaction
    open suspend fun restoreAll(
        backup: LibraryStock,
        pointsAfter: (trackId: Long, pointId: Long) -> List<TrackPointEntity>,
        takePhoto: (String) -> String?,
    ): RestorePreview {
        RestoreRules.checkTracks(backup.tracks)?.let { throw RestoreException(it, "Trackpunkte aller Tracks") }
        val before = stock()
        val plan = RestorePlanner.plan(before, backup)
        val folderIds = mutableMapOf<String, Long>()
        for (folder in before.folders) folderIds.putIfAbsent(RestorePlanner.folderKey(folder.name), folder.id)
        for (folder in plan.newFolders) {
            val id = insertFolder(folder.copy(id = 0))
            check(id > 0) { "Ordner nicht angelegt" }
            folderIds[RestorePlanner.folderKey(folder.name)] = id
        }
        fun folderFor(backupId: Long?) = plan.folderNames[backupId]?.let { folderIds.getValue(RestorePlanner.folderKey(it)) }
        for ((track, pointCount) in plan.newTracks) {
            val trackId = insertTrack(track.copy(id = 0, folderId = folderFor(track.folderId)))
            RestoreRules.copyPages(pointCount, { pointsAfter(track.id, it) }) { page ->
                insertTrackPoints(page.map { it.copy(id = 0, trackId = trackId) })
            }
        }
        insertPoints(plan.newPoints.map { it.copy(id = 0, folderId = folderFor(it.folderId), photo = it.photo?.let(takePhoto)) })
        return plan.preview
    }

    // --- Löschen mit Rückgängig und Ordner umbenennen (TF-LIBRARY). ---

    /** Zahl und letzte Id der Punkte eines Tracks: ändert sich, wenn er weiter aufgezeichnet wurde. */
    @Query("SELECT trackId, COUNT(*) AS points, MAX(id) AS lastPointId FROM track_point WHERE trackId = :trackId GROUP BY trackId")
    abstract suspend fun trackFingerprint(trackId: Long): TrackFingerprint?

    /** Gespeicherten Track löschen und samt Trackpunkten zurückgeben (für [putBackTrack]); null = gibt es nicht (mehr). */
    @Transaction
    open suspend fun takeTrack(trackId: Long): DeletedTrack? {
        val track = track(trackId)?.takeIf { it.state == TrackState.SAVED } ?: return null
        val points = trackPoints(trackId)
        deleteSavedTrack(trackId)
        return DeletedTrack(track, points)
    }

    /** Punkt löschen und zurückgeben (für [putBackPoint]); null = gibt es nicht (mehr). */
    @Transaction
    open suspend fun takePoint(pointId: Long): PointEntity? = point(pointId)?.also { deletePoint(pointId) }

    /**
     * Gelöschten Track unverändert wieder einfügen, ganz oder gar nicht, mit denselben Ids. Ist sein Ordner inzwischen
     * weg, landet er „ohne Ordner“. Gibt es ihn schon wieder, ändert sich nichts.
     */
    @Transaction
    open suspend fun putBackTrack(deleted: DeletedTrack) {
        if (track(deleted.track.id) != null) return
        insertTrack(deleted.track.copy(folderId = existingFolder(deleted.track.folderId)))
        insertTrackPoints(deleted.points)
    }

    /** Wie [putBackTrack] für einen Punkt. */
    @Transaction
    open suspend fun putBackPoint(point: PointEntity) {
        if (point(point.id) != null) return
        insertPoint(point.copy(folderId = existingFolder(point.folderId)))
    }

    private suspend fun existingFolder(folderId: Long?): Long? = folderId?.let { folder(it) }?.id

    @Query("UPDATE folder SET name = :name WHERE id = :folderId")
    abstract suspend fun setFolderName(folderId: Long, name: String): Int

    /**
     * Ordner umbenennen; Inhalt und Sichtbarkeit bleiben. Heißt schon ein anderer Ordner so (Groß-/Kleinschreibung und
     * Ränder egal, auch bei Umlauten), ändert sich nichts: Zwei gleiche Namen wären nicht zu unterscheiden.
     */
    @Transaction
    open suspend fun renameFolder(folderId: Long, name: String): FolderRename {
        val folders = allFolders()
        return when {
            folders.none { it.id == folderId } -> FolderRename.GONE
            name.isBlank() -> FolderRename.EMPTY
            Library.nameTaken(name, folderId, folders) -> FolderRename.TAKEN
            setFolderName(folderId, name.trim()) == 1 -> FolderRename.DONE
            else -> FolderRename.GONE
        }
    }

    companion object {
        const val MAX_IDS_PER_QUERY = 500
    }
}

package de.ctreitges.locuscraft.library

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * [LibraryDao] im Speicher für Tests ohne Datenbank: Die mehrschrittigen Funktionen (takeTrack, renameFolder …) sind die
 * echten, nur die einzelnen Abfragen sind nachgebaut. Mit [writeError] schlägt jedes Schreiben fehl (Speicher voll).
 * Kein Ersatz für die Tests mit Room: Rollback, Kaskaden und SQL prüft nur die echte Datenbank.
 */
open class MemoryLibraryDao : LibraryDao() {
    data class Data(
        val folders: List<FolderEntity> = emptyList(),
        val tracks: List<TrackEntity> = emptyList(),
        val trackPoints: List<TrackPointEntity> = emptyList(),
        val points: List<PointEntity> = emptyList(),
        val lastId: Long = 0,
    )

    val data = MutableStateFlow(Data())
    @Volatile var writeError: Exception? = null

    /** Solange gesetzt und offen, wartet das Einfügen von Punkten und Tracks (langsames Schreiben). */
    @Volatile var slowInsert: CompletableDeferred<Unit>? = null

    private fun write(change: (Data) -> Data) {
        writeError?.let { throw it }
        data.value = change(data.value)
    }

    private fun newId(given: Long): Long {
        if (given == 0L) data.value = data.value.copy(lastId = data.value.lastId + 1)
        return if (given == 0L) data.value.lastId else given
    }

    private fun folderShown(id: Long?) = data.value.folders.firstOrNull { it.id == id }?.visible ?: true

    override fun observeFolders(): Flow<List<FolderEntity>> = data.map { it.folders.sortedBy { f -> f.name.lowercase() } }
    override fun observeSavedTracks() = data.map { d -> d.tracks.filter { it.state == TrackState.SAVED }.sortedByDescending { it.startedAtMillis } }
    override fun observePoints(): Flow<List<PointEntity>> = data.map { it.points.sortedBy { p -> p.name.lowercase() } }
    override fun observeMapPoints() = data.map { d -> d.points.filter { it.visible && folderShown(it.folderId) } }
    override fun observeMapTrackIds() =
        data.map { d -> d.tracks.filter { it.state == TrackState.SAVED && it.visible && folderShown(it.folderId) }.map { it.id } }
    override fun observeLastRecordedTrack() =
        data.map { d -> d.tracks.filter { it.state == TrackState.SAVED && it.activeMillis > 0 }.maxByOrNull { it.id } }

    override suspend fun pointsOf(trackIds: List<Long>) = data.value.trackPoints.filter { it.trackId in trackIds }
    override suspend fun trackPoints(trackId: Long) = data.value.trackPoints.filter { it.trackId == trackId }
    override suspend fun trackFingerprints() =
        data.value.trackPoints.groupBy { it.trackId }.map { (id, p) -> TrackFingerprint(id, p.size, p.maxOf { it.id }) }
    override suspend fun trackFingerprint(trackId: Long) = trackFingerprints().firstOrNull { it.trackId == trackId }
    override suspend fun point(pointId: Long) = data.value.points.firstOrNull { it.id == pointId }
    override suspend fun folder(folderId: Long) = data.value.folders.firstOrNull { it.id == folderId }
    override suspend fun track(trackId: Long) = data.value.tracks.firstOrNull { it.id == trackId }
    override suspend fun photosIn(folderId: Long) = data.value.points.filter { it.folderId == folderId }.mapNotNull { it.photo }
    override suspend fun allPhotos() = data.value.points.mapNotNull { it.photo }
    override suspend fun folderId(name: String) = data.value.folders.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
    override suspend fun savedTracksIn(folderId: Long?) = allSavedTracks().filter { it.folderId == folderId }
    override suspend fun pointsIn(folderId: Long?) = data.value.points.filter { it.folderId == folderId }
    override suspend fun allFolders() = data.value.folders
    override suspend fun allSavedTracks() = data.value.tracks.filter { it.state == TrackState.SAVED }
    override suspend fun allPoints() = data.value.points

    override suspend fun setFolderVisible(folderId: Long, visible: Boolean) = folders { if (it.id == folderId) it.copy(visible = visible) else it }
    override suspend fun setTrackVisible(trackId: Long, visible: Boolean) = tracks { if (it.id == trackId) it.copy(visible = visible) else it }
    override suspend fun setPointVisible(pointId: Long, visible: Boolean) = points { if (it.id == pointId) it.copy(visible = visible) else it }
    override suspend fun showFolderOfTrack(trackId: Long) = setFolderVisible(track(trackId)?.folderId ?: -1, true)
    override suspend fun showFolderOfPoint(pointId: Long) = setFolderVisible(point(pointId)?.folderId ?: -1, true)
    override suspend fun updatePoint(point: PointEntity) = points { if (it.id == point.id) point else it }
    override suspend fun setFolderName(folderId: Long, name: String): Int {
        folders { if (it.id == folderId) it.copy(name = name) else it }
        return data.value.folders.count { it.id == folderId }
    }
    override suspend fun updateTrackDetails(trackId: Long, name: String, description: String, activity: String, folderId: Long?): Int {
        tracks {
            if (it.id == trackId) {
                it.copy(name = name, description = description, activity = TrackActivity.valueOf(activity), folderId = folderId)
            } else {
                it
            }
        }
        return data.value.tracks.count { it.id == trackId }
    }

    override suspend fun insertFolder(folder: FolderEntity): Long {
        val id = newId(folder.id)
        write { it.copy(folders = it.folders + folder.copy(id = id)) }
        return id
    }
    override suspend fun insertPoint(point: PointEntity): Long {
        slowInsert?.await()
        val id = newId(point.id)
        write { it.copy(points = it.points + point.copy(id = id)) }
        return id
    }
    override suspend fun insertTrack(track: TrackEntity): Long {
        slowInsert?.await()
        val id = newId(track.id)
        write { it.copy(tracks = it.tracks + track.copy(id = id)) }
        return id
    }
    override suspend fun insertPoints(points: List<PointEntity>) = points.forEach { insertPoint(it) }
    override suspend fun insertTrackPoints(points: List<TrackPointEntity>) {
        val withIds = points.map { it.copy(id = newId(it.id)) }
        write { it.copy(trackPoints = (it.trackPoints + withIds).sortedBy { p -> p.id }) }
    }
    override suspend fun copyTrackPoints(fromTrackId: Long, toTrackId: Long) =
        insertTrackPoints(trackPoints(fromTrackId).map { it.copy(id = 0, trackId = toTrackId) })

    override suspend fun deletePoint(pointId: Long) = write { d -> d.copy(points = d.points.filter { it.id != pointId }) }
    override suspend fun deletePointsIn(folderId: Long) = write { d -> d.copy(points = d.points.filter { it.folderId != folderId }) }
    override suspend fun deleteFolderRow(folderId: Long) = write { d -> d.copy(folders = d.folders.filter { it.id != folderId }) }
    override suspend fun deleteSavedTrack(trackId: Long) = deleteTracks { it.id == trackId }
    override suspend fun deleteSavedTracksIn(folderId: Long) = deleteTracks { it.folderId == folderId }

    private fun deleteTracks(which: (TrackEntity) -> Boolean) = write { d ->
        val gone = d.tracks.filter { it.state == TrackState.SAVED && which(it) }.map { it.id }.toSet()
        d.copy(tracks = d.tracks.filter { it.id !in gone }, trackPoints = d.trackPoints.filter { it.trackId !in gone })
    }

    private fun folders(change: (FolderEntity) -> FolderEntity) = write { it.copy(folders = it.folders.map(change)) }
    private fun tracks(change: (TrackEntity) -> TrackEntity) = write { it.copy(tracks = it.tracks.map(change)) }
    private fun points(change: (PointEntity) -> PointEntity) = write { it.copy(points = it.points.map(change)) }
}

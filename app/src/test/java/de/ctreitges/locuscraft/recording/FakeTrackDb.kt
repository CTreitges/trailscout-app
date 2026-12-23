package de.ctreitges.locuscraft.recording

import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.TrackDao
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * Datenbank im Speicher für Tests des Dienstes, nur mit der Aufzeichnung. Mit [writeError] schlägt jedes Schreiben fehl
 * (Speicher voll). Kein Ersatz für die Tests mit Room (RecordingServiceTest): SQL prüft nur die echte Datenbank.
 */
class FakeTrackDb : AppDatabase() {
    private val tracks = MutableStateFlow(emptyList<TrackEntity>())
    val points = MutableStateFlow(emptyList<TrackPointEntity>())
    @Volatile var writeError: Exception? = null

    private val dao = object : TrackDao {
        override suspend fun insertTrack(track: TrackEntity): Long = tracks.add(track.copy(id = tracks.value.size + 1L)) { it.id }

        override suspend fun updateTrack(track: TrackEntity) {
            writeError?.let { throw it }
            tracks.value = tracks.value.map { if (it.id == track.id) track else it }
        }

        override suspend fun deleteTrack(trackId: Long) {
            tracks.value = tracks.value.filter { it.id != trackId }
        }

        override suspend fun insertPoint(point: TrackPointEntity): Long = points.add(point.copy(id = points.value.size + 1L)) { it.id }

        override fun observePoints(trackId: Long): Flow<List<TrackPointEntity>> = points.map { all -> all.filter { it.trackId == trackId } }

        override suspend fun lastPoint(trackId: Long): TrackPointEntity? = points.value.lastOrNull { it.trackId == trackId }

        override suspend fun activeTrack(): TrackEntity? = tracks.value.lastOrNull { it.state != TrackState.SAVED }

        override fun observeActiveTrack(): Flow<TrackEntity?> = tracks.map { all -> all.lastOrNull { it.state != TrackState.SAVED } }
    }

    private fun <T> MutableStateFlow<List<T>>.add(row: T, id: (T) -> Long): Long {
        writeError?.let { throw it }
        value = value + row
        return id(row)
    }

    override fun trackDao(): TrackDao = dao

    override fun libraryDao(): LibraryDao = throw UnsupportedOperationException()

    override suspend fun clearAllTables() = throw UnsupportedOperationException()

    companion object {
        /** Eine Datenbank je Prozess: Dienst und Test bekommen [db]; null = wieder die echte. */
        fun use(db: AppDatabase?) {
            AppDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, db)
        }
    }
}

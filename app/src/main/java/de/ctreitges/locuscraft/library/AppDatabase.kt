package de.ctreitges.locuscraft.library

import android.content.Context
import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.Update
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.flow.Flow

// Context7: Room 3.0 — Klassen in androidx.room3, DAO-Funktionen suspend bzw. Flow, Code-Erzeugung nur per KSP,
// Treiber per setDriver; Migrationen mit SQLiteConnection (Migrations.kt).

/** Art der Bewegung: Aufzeichnungsprofil und gespeicherte Aktivität. Wird als Name (TEXT) gespeichert. */
enum class TrackActivity { WALK, BIKE }

/** Herkunft eines Tracks: aufgezeichnet bzw. übernommen (TRACK) oder im Planer geplant (ROUTE). Als Name (TEXT). */
enum class TrackKind { TRACK, ROUTE }

/** Lebenslauf eines Tracks; alles außer SAVED ist „die laufende Aufzeichnung“ (höchstens eine). */
enum class TrackState { RECORDING, PAUSED, STOPPED, SAVED }

/** Ordner der Bibliothek; [visible] = false blendet alles darin auf der Karte aus (Inhalt behält eigene Sichtbarkeit). */
@Entity(tableName = "folder", indices = [Index(value = ["name"], unique = true)])
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val visible: Boolean = true,
)

/**
 * Ein Track. Während der Aufzeichnung steht der ganze Zustand hier (nicht nur im Speicher), damit der Dienst nach
 * einem Prozessende genau dort weitermacht: [state], bisher gezählte Bewegungszeit [activeMillis] und Beginn des
 * laufenden Abschnitts [resumedAtMillis] (null = pausiert oder beendet).
 */
@Entity(tableName = "track")
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startedAtMillis: Long,
    // Ohne defaultValue: Room prüft den Standardwert dann nicht; die Migration setzt ihn nur für Altzeilen.
    val description: String = "",
    val activity: TrackActivity = TrackActivity.WALK,
    val state: TrackState = TrackState.SAVED,
    val folderId: Long? = null,
    val activeMillis: Long = 0,
    val resumedAtMillis: Long? = null,
    val endedAtMillis: Long? = null,
    /** Auf der Karte zeigen (nur gespeicherte Tracks; zusätzlich muss der Ordner sichtbar sein). */
    val visible: Boolean = true,
    /** Geplante Route oder Track; in der Bibliothek unterscheidbar (M2a Teil 3). */
    val kind: TrackKind = TrackKind.TRACK,
    /** Nur geplante Routen: von der Engine geschätzte Dauer in Sekunden und Anstieg in Metern. */
    val plannedDurationS: Int? = null,
    val plannedAscentM: Int? = null,
)

@Entity(
    tableName = "track_point",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("trackId")],
)
data class TrackPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: Long,
    val lat: Double,
    val lon: Double,
    val timeMillis: Long,
    val altitudeM: Double?,
    /** Abschnitt: nach jeder Pause +1, damit Linie und Strecke nicht über die Pause hinweg verbinden. */
    @ColumnInfo(name = "segment") val segment: Int = 0,
)

/**
 * Eigener Punkt (Wegpunkt) aus langem Tippen auf die Karte; [symbol] = Name aus `PointSymbol`. Wird der Ordner
 * gelöscht, gehen seine Punkte mit (CASCADE als Absicherung; die Bibliothek löscht ohnehin alles in einer Transaktion).
 */
@Entity(
    tableName = "point",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("folderId")],
)
data class PointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val lat: Double,
    val lon: Double,
    val symbol: String,
    val note: String = "",
    val folderId: Long? = null,
    val visible: Boolean = true,
    val createdAtMillis: Long,
    /**
     * Foto (F25): Dateiname im App-eigenen Ordner `files/point-photos/` (PointPhotos), null = ohne Foto. Die Datei liegt
     * außerhalb der Datenbank; LibraryController löscht sie mit dem Punkt bzw. Ordner.
     */
    val photo: String? = null,
)

/**
 * Nur die laufende Aufzeichnung (Dienst und Kartenbildschirm). Ordner, gespeicherte Tracks und deren Punkte liest und
 * ändert allein [LibraryDao]: jede Abfrage gibt es nur einmal.
 */
@Dao
interface TrackDao {
    @Insert
    suspend fun insertTrack(track: TrackEntity): Long

    @Update
    suspend fun updateTrack(track: TrackEntity)

    @Query("DELETE FROM track WHERE id = :trackId")
    suspend fun deleteTrack(trackId: Long)

    @Insert
    suspend fun insertPoint(point: TrackPointEntity): Long

    @Query("SELECT * FROM track_point WHERE trackId = :trackId ORDER BY id")
    fun observePoints(trackId: Long): Flow<List<TrackPointEntity>>

    @Query("SELECT * FROM track_point WHERE trackId = :trackId ORDER BY id DESC LIMIT 1")
    suspend fun lastPoint(trackId: Long): TrackPointEntity?

    /** Die laufende (aufzeichnende, pausierte oder noch nicht gespeicherte) Aufzeichnung. */
    @Query("SELECT * FROM track WHERE state != 'SAVED' ORDER BY id DESC LIMIT 1")
    suspend fun activeTrack(): TrackEntity?

    @Query("SELECT * FROM track WHERE state != 'SAVED' ORDER BY id DESC LIMIT 1")
    fun observeActiveTrack(): Flow<TrackEntity?>
}

@Database(
    entities = [FolderEntity::class, TrackEntity::class, TrackPointEntity::class, PointEntity::class],
    version = 5,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao

    abstract fun libraryDao(): LibraryDao

    companion object {
        const val NAME = "locuscraft.db"

        @Volatile private var instance: AppDatabase? = null

        /** Eine Datenbank je Prozess; Activity und Aufzeichnungsdienst teilen sie. */
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: build(context.applicationContext, NAME).also { instance = it }
        }

        fun build(context: Context, name: String): AppDatabase =
            Room.databaseBuilder<AppDatabase>(context, name)
                .addMigrations(*Migrations.ALL)
                .setDriver(AndroidSQLiteDriver())
                .build()
    }
}

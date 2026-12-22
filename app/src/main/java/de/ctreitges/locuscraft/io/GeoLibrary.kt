package de.ctreitges.locuscraft.io

import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.map.MapFiles
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.recording.LiveValues

/** Ein Track zum Einfügen: Zeile und Trackpunkte (trackId wird in der Transaktion gesetzt). */
data class ImportTrack(val track: TrackEntity, val points: List<TrackPointEntity>)

/** Alles, was ein Import neu anlegt; Ordner per Name (vorhandener gleichen Namens wird mitbenutzt). */
data class ImportPlan(val folderName: String, val tracks: List<ImportTrack>, val points: List<PointEntity>)

/** Übernommene Mengen für die Rückmeldung. */
data class ImportCounts(val tracks: Int, val trackPoints: Int, val points: Int)

/** Umwandlung zwischen Datei-Inhalt ([GeoDocument]) und Bibliothek, als reine Funktionen. */
object GeoLibrary {
    /**
     * Import legt nur neu an (T9): neue Tracks (gespeichert, sichtbar) und Punkte. Trackpunkte ohne Zeit bekommen 0
     * („unbekannt“); Startzeit = erste bekannte Zeit, sonst [nowMillis]. Leere Namen → [trackName]/[pointName] mit
     * laufender Nummer. Unbekannte Symbole → Stecknadel.
     */
    fun plan(
        doc: GeoDocument,
        folderName: String,
        nowMillis: Long,
        trackName: (Int) -> String,
        pointName: (Int) -> String,
    ): ImportPlan {
        val tracks = doc.tracks.mapIndexed { i, t ->
            val times = t.segments.asSequence().flatten().mapNotNull { it.timeMillis }
            val first = times.firstOrNull()
            val track = TrackEntity(
                name = t.name.ifBlank { trackName(i + 1) },
                startedAtMillis = first ?: nowMillis,
                description = t.description,
                activity = t.activity ?: TrackActivity.WALK,
                state = TrackState.SAVED,
                endedAtMillis = times.lastOrNull(),
            )
            val points = t.segments.flatMapIndexed { segment, positions ->
                positions.map { p ->
                    TrackPointEntity(trackId = 0, lat = p.lat, lon = p.lon, timeMillis = p.timeMillis ?: 0, altitudeM = p.altitudeM, segment = segment)
                }
            }
            ImportTrack(track, points)
        }
        val points = doc.waypoints.mapIndexed { i, w ->
            PointEntity(
                name = w.name.ifBlank { pointName(i + 1) },
                lat = w.lat,
                lon = w.lon,
                symbol = PointSymbol.of(w.symbol.orEmpty()).name,
                note = w.note,
                createdAtMillis = nowMillis,
            )
        }
        return ImportPlan(folderName.trim(), tracks, points)
    }

    /**
     * Export: gespeicherte Tracks samt Trackpunkten und Punkte als Datei-Inhalt; Zeit 0 = unbekannt → ohne Zeit.
     * [photoLink]: Foto-Verweis (Dateiname → Pfad) nur in der Sicherung, wo die Fotos mitkommen — beim Teilen zeigte der
     * Verweis ins Leere (Review PR #33).
     */
    fun document(
        name: String,
        tracks: List<Pair<TrackEntity, List<TrackPointEntity>>>,
        points: List<PointEntity>,
        photoLink: ((String) -> String)? = null,
    ) = GeoDocument(
        name = name,
        tracks = tracks.map { (t, trackPoints) ->
            GeoTrack(
                name = t.name,
                description = t.description,
                activity = t.activity,
                segments = LiveValues.segments(trackPoints).map { segment ->
                    segment.map { GeoPosition(it.lat, it.lon, it.timeMillis.takeIf { ms -> ms > 0 }, it.altitudeM) }
                },
            )
        },
        waypoints = points.map {
            GeoWaypoint(it.name, it.lat, it.lon, null, it.note, it.symbol, photoLink?.let { link -> it.photo?.let(link) })
        },
    )

    /**
     * Sicherer Dateiname für den Export aus einem Titel: Umlaute umschrieben, übrige Sonderzeichen zu „_“, höchstens
     * 60 Zeichen; nie ein Pfad (T4/T14).
     */
    fun fileName(title: String, format: GeoFormat): String = "${safeBase(title, "export")}.${format.extension}"

    /** Sicherer Namensteil (auch für Ordner der Sicherung): wie [fileName], ohne Endung; leer → [fallback]. */
    fun safeBase(title: String, fallback: String): String =
        MapFiles.transliterate(title).replace(UNSAFE, "_").trim('_').take(MAX_FILE_BASE).ifEmpty { fallback }

    private val UNSAFE = Regex("[^A-Za-z0-9_-]+")
    private const val MAX_FILE_BASE = 60
}

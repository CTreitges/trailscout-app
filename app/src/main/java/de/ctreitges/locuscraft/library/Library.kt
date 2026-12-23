package de.ctreitges.locuscraft.library

import de.ctreitges.locuscraft.recording.LiveValues

/** Grundwerte eines gespeicherten Tracks für die Bibliothek. */
data class TrackSummary(val lengthM: Double, val durationMillis: Long)

/** Stand der Punkte eines Tracks: Zahl und letzte Punkt-Id (AUTOINCREMENT), für fertige Linien als Datei. */
data class TrackFingerprint(val trackId: Long, val points: Int, val lastPointId: Long)

/**
 * Eine Gruppe der Bibliothek: ein Ordner oder (folder = null) alles ohne Ordner. Filtern nur mit [copy]: [trackTotal] und
 * [pointTotal] nennen dann weiter den ganzen Inhalt, denn „Ordner löschen“ löscht auch, was der Filter ausblendet.
 */
data class FolderGroup(
    val folder: FolderEntity?,
    val tracks: List<TrackEntity>,
    val points: List<PointEntity>,
    val trackTotal: Int = tracks.size,
    val pointTotal: Int = points.size,
) {
    val isEmpty: Boolean get() = tracks.isEmpty() && points.isEmpty()
}

/** Reine Regeln der Bibliothek (ohne Android), damit sie per Unit-Test prüfbar sind. */
object Library {
    /** Gleiche Regel wie die Kartenabfragen in [LibraryDao]: Objekt sichtbar und Ordner (falls vorhanden) sichtbar. */
    fun shownOnMap(itemVisible: Boolean, folder: FolderEntity?): Boolean = itemVisible && (folder?.visible ?: true)

    /** Gibt es zum eingegebenen Namen (Ränder und Groß-/Kleinschreibung egal) einen ausgeblendeten Ordner? */
    fun isHiddenFolder(name: String, folders: List<FolderEntity>): Boolean {
        val trimmed = name.trim()
        return trimmed.isNotEmpty() && folders.any { !it.visible && asciiLower(it.name) == asciiLower(trimmed) }
    }

    /** Heißt schon ein anderer Ordner als [folderId] so? Ränder und Groß-/Kleinschreibung egal, auch bei Umlauten. */
    fun nameTaken(name: String, folderId: Long, folders: List<FolderEntity>): Boolean =
        folders.any { it.id != folderId && it.name.trim().equals(name.trim(), ignoreCase = true) }

    /** Wie SQLite COLLATE NOCASE (Ordnersuche in [LibraryDao.folderId]): nur A–Z, Umlaute bleiben verschieden. */
    private fun asciiLower(s: String): String = String(CharArray(s.length) { i -> s[i].let { if (it in 'A'..'Z') it + 32 else it } })

    /**
     * Ordner in der gegebenen Reihenfolge (auch leere), danach „ohne Ordner“, falls dort etwas liegt. Ein Track mit
     * unbekannter Ordner-Id landet bei „ohne Ordner“ statt zu verschwinden.
     */
    fun groups(folders: List<FolderEntity>, tracks: List<TrackEntity>, points: List<PointEntity>): List<FolderGroup> {
        val known = folders.map { it.id }.toSet()
        val result = folders.map { f ->
            FolderGroup(f, tracks.filter { it.folderId == f.id }, points.filter { it.folderId == f.id })
        }
        val loose = FolderGroup(
            folder = null,
            tracks = tracks.filter { it.folderId == null || it.folderId !in known },
            points = points.filter { it.folderId == null || it.folderId !in known },
        )
        return if (loose.isEmpty) result else result + loose
    }

    /**
     * Länge ohne Pausen-Wege (je Abschnitt); Dauer = geschätzte Dauer einer geplanten Route bzw. Bewegungszeit der
     * Aufzeichnung, für ältere Tracks ohne diese Angabe (z. B. importiert) die Spanne zwischen erster und letzter
     * bekannter Zeit. Zeit 0 = unbekannt (Import ohne Zeitangabe) zählt nicht mit.
     */
    fun summary(track: TrackEntity, points: List<TrackPointEntity>): TrackSummary {
        val first = points.firstOrNull { it.timeMillis > 0 }?.timeMillis
        val last = points.lastOrNull { it.timeMillis > 0 }?.timeMillis
        val duration = when {
            track.plannedDurationS != null -> track.plannedDurationS * 1000L
            track.activeMillis > 0 -> track.activeMillis
            first != null && last != null -> (last - first).coerceAtLeast(0)
            else -> 0
        }
        return TrackSummary(LiveValues.distanceMeters(points), duration)
    }
}

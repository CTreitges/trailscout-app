package de.ctreitges.locuscraft.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.library.DeletedTrack
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.ui.NoticeAction
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Ein Vorgang, zu dem die Meldung einen Knopf hat, meist „Rückgängig“ ([action]). Das Objekt selbst ist die Kennung: Eine Meldung trägt ihren Vorgang, ihr
 * Text ([message]) entscheidet nie, wen der Knopf trifft. Darum keine `data class`.
 */
interface Undoable {
    val message: String
    val action: NoticeAction get() = NoticeAction.UNDO
}

/** Punkt [pointId] liegt im ausgeblendeten Ordner [folderId]; „Einblenden“ zeigt diesen Punkt und seinen Ordner. */
class HiddenPoint(val folderId: Long, val pointId: Long, override val message: String) : Undoable {
    override val action get() = NoticeAction.SHOW_FOLDER
}

/** Gelöschter Eintrag, der noch zurückkommen kann. */
sealed interface DeletedItem : Undoable {
    val name: String
    val photo: String?

    class Track(val deleted: DeletedTrack, override val message: String) : DeletedItem {
        override val name get() = deleted.track.name
        override val photo get() = null
    }

    class Point(val point: PointEntity, override val message: String) : DeletedItem {
        override val name get() = point.name
        override val photo get() = point.photo
    }
}

/**
 * Merkt sich Gelöschtes. In der Datenbank ist es sofort weg; die Fotodatei eines Punkts bleibt, solange er hier steht.
 *
 * Jeder Eintrag bleibt in [waiting], bis sein „Rückgängig“ lange genug am Stück zu sehen war oder der Nutzer die Meldung
 * schließt ([forget]). Andere Meldungen und weiteres Löschen verdrängen nur die Anzeige. Ab dem Tipp auf „Rückgängig“
 * gilt keine Frist mehr: Das Gelöschte wird geschrieben oder steht, wenn das scheitert, in [failed], bis es zurück ist
 * oder der Nutzer es verwirft. [app] gilt für die ganze App, damit Drehen nichts verwirft.
 */
class UndoDelete {
    /** „Rückgängig“ steht noch aus, das neueste zuerst. */
    var waiting by mutableStateOf<List<DeletedItem>>(emptyList())
        private set

    /** „Rückgängig“ gescheitert (Speicher voll), das älteste zuerst: Ein neuer Fehler tauscht den Hinweis nicht aus. */
    var failed by mutableStateOf<List<DeletedItem>>(emptyList())
        private set

    /** Wird gerade zurückgeschrieben. */
    private var restoring = emptyList<DeletedItem>()

    /** Fotos von Punkten, die gerade gelöscht werden und noch nicht in [waiting] stehen. */
    private var leaving = emptyList<String>()

    /** Fotos, die noch gebraucht werden, falls ihr Punkt zurückkommt. */
    val heldPhotos: List<String> get() = (waiting + failed + restoring).mapNotNull { it.photo } + leaving

    /** Der gelöschte Punkt [pointId], solange „Rückgängig“ ihn noch zurückholen kann. */
    fun point(pointId: Long): PointEntity? =
        (waiting + failed + restoring).firstNotNullOfOrNull { item -> (item as? DeletedItem.Point)?.point?.takeIf { it.id == pointId } }

    /**
     * Löscht mit [take] und merkt sich das Gelöschte; null = es gab nichts zu löschen. Endet die Activity dazwischen,
     * wird trotzdem gemerkt. [photo] bleibt auch währenddessen liegen.
     */
    suspend fun delete(photo: String?, take: suspend () -> DeletedItem?): DeletedItem? = withContext(NonCancellable) {
        val held = listOfNotNull(photo)
        leaving = leaving + held
        try {
            take()?.also { waiting = listOf(it) + waiting }
        } finally {
            leaving = leaving - held.toSet()
        }
    }

    /** „Rückgängig“ für [item] ist vorbei: endgültig gelöscht. Liefert das Foto, das jetzt niemand mehr braucht. */
    fun forget(item: DeletedItem): String? {
        if (item !in waiting) return null
        waiting = waiting - item
        return item.photo
    }

    /** „Rückgängig“ für [item]: aus der Frist nehmen, danach [putBack]. false = erledigt oder abgelaufen. */
    fun take(item: DeletedItem): Boolean {
        if (item !in waiting) return false
        restoring = restoring + item
        waiting = waiting - item
        return true
    }

    /** Noch einmal versuchen, danach [putBack]. false = steht nicht (mehr) in [failed], etwa beim zweiten Tipp. */
    fun retake(item: DeletedItem): Boolean {
        if (item !in failed) return false
        restoring = restoring + item
        failed = failed - item
        return true
    }

    /** Der Nutzer verzichtet darauf. Liefert das Foto, das jetzt niemand mehr braucht. */
    fun discard(item: DeletedItem): String? {
        if (item !in failed) return null
        failed = failed - item
        return item.photo
    }

    /** Stellt [item] wieder her; bei einem Fehler steht es danach in [failed]. */
    suspend fun putBack(item: DeletedItem, lib: LibraryDao) {
        try {
            when (item) {
                is DeletedItem.Track -> lib.putBackTrack(item.deleted)
                is DeletedItem.Point -> lib.putBackPoint(item.point)
            }
        } catch (e: Exception) {
            failed = failed + item
            throw e
        } finally {
            restoring = restoring - item
        }
    }

    companion object {
        val app = UndoDelete()
    }
}

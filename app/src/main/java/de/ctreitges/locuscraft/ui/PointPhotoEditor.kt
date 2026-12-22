package de.ctreitges.locuscraft.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.io.PointPhotos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Foto im offenen Punkt-Bildschirm (F25): übernehmen (Kamera, Fotoauswahl), wechseln, entfernen. Der Punkt selbst
 * gehört dem [LibraryController] ([edit] lesen, [update] schreiben); ein Foto, das nie gespeichert wird, löscht dieser
 * Baustein sofort wieder ([drop]).
 */
class PointPhotoEditor(
    private val context: Context,
    private val scope: CoroutineScope,
    val photos: PointPhotos,
    private val edit: () -> PointEdit?,
    private val update: (PointEdit) -> Unit,
) {
    /** Foto wird gerade übernommen (verkleinern, ohne EXIF speichern); solange ist Speichern gesperrt. */
    var busy by mutableStateOf(false)
        private set

    /** Hinweis im Punkt-Bildschirm (keine Kamera, Foto unlesbar); der Punkt geht trotzdem. */
    var hint by mutableStateOf<String?>(null)

    /** Ziel für die Kamera-App; null, wenn der Speicher nicht bereitsteht. */
    fun cameraTarget(): Uri? = try {
        photos.cameraTarget()
    } catch (e: RuntimeException) { // FileProvider, Speicher
        Log.w(TAG, "Kamera-Ziel fehlt", e)
        null
    }

    fun onCameraResult(saved: Boolean) {
        if (saved) import { photos.importCameraShot() }
    }

    fun onPhotoPicked(uri: Uri?) {
        if (uri != null) import { photos.import(uri) }
    }

    /** Keine Kamera-App (oder sie ließ sich nicht starten): Hinweis, der Punkt geht ohne Foto. */
    fun cameraMissing() {
        hint = context.getString(R.string.point_photo_no_camera)
    }

    /** Keine Fotoauswahl auf dem Gerät (Review PR #33: nicht „keine Kamera“ melden). */
    fun pickerMissing() {
        hint = context.getString(R.string.point_photo_no_picker)
    }

    fun remove() {
        edit()?.let { set(it, null) }
        hint = null
    }

    /** Foto-Datei im Hintergrund löschen. */
    fun drop(name: String) {
        scope.launch(Dispatchers.IO) { photos.delete(name) }
    }

    /**
     * Foto übernehmen und dem offenen Punkt geben. Ist der Punkt inzwischen zu oder ein anderer offen, wird das Foto
     * gleich wieder gelöscht (nichts verwaist).
     */
    private fun import(load: suspend () -> String?) {
        val started = edit() ?: return
        busy = true
        hint = null
        scope.launch {
            val name = try {
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) { // unlesbares Bild, Speicher voll
                failed(e)
            } catch (e: RuntimeException) {
                failed(e)
            } catch (e: OutOfMemoryError) {
                failed(e)
            } finally {
                busy = false
            }
            if (name == null) return@launch
            val current = edit()
            if (current == null || current.isNew != started.isNew || current.point.id != started.point.id ||
                current.point.createdAtMillis != started.point.createdAtMillis
            ) {
                drop(name)
            } else {
                set(current, name)
            }
        }
    }

    private fun failed(e: Throwable): String? {
        Log.w(TAG, "Foto nicht übernommen", e)
        hint = context.getString(R.string.point_photo_failed)
        return null
    }

    /** Foto im Formular wechseln; ein vorher gewähltes, noch nicht gespeichertes Foto wird gelöscht. */
    private fun set(current: PointEdit, name: String?) {
        current.pendingPhoto?.takeIf { it != name }?.let(::drop)
        update(current.copy(point = current.point.copy(photo = name)))
    }

    private companion object {
        const val TAG = "TrailScoutPhoto"
    }
}

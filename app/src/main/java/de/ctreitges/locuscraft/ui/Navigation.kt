package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.ui.components.tsImePadding

/**
 * Deckende Fläche über der Karte für Punkt-, Speichern- und Bibliotheksbildschirm. Die Karte bleibt darunter
 * eingehängt; die Material-Fläche fängt Berührungen ab, damit nichts zur Karte durchgeht.
 * Der Inhalt endet über der Tastatur (Audit S7), auch in Bildschirmen ohne `TsFormScaffold`.
 */
@Composable
fun ScreenOverlay(content: @Composable () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(Modifier.tsImePadding(), propagateMinConstraints = true) { content() }
    }
}

/** Hauptbildschirme (Karte, Bibliothek, Einstellungen); Speichern- und Punkt-Bildschirm liegen je nach Zustand darüber. */
enum class Screen { MAP, LIBRARY, SETTINGS }

/**
 * Punkt im Punkt-Bildschirm: neu (nach langem Tippen, noch nicht gespeichert) oder vorhanden. Das Foto im Formular
 * steht in [point] (`photo`); [savedPhoto] ist das Foto in der Datenbank. Weicht es ab, ist das Foto im Formular
 * noch nicht gespeichert — Abbrechen löscht es, Speichern löscht stattdessen das alte.
 */
data class PointEdit(val point: PointEntity, val isNew: Boolean, val savedPhoto: String? = if (isNew) null else point.photo) {
    /** Foto im Formular ist neu (noch in keiner gespeicherten Zeile). */
    val pendingPhoto: String? get() = point.photo?.takeIf { it != savedPhoto }

    /** Für onSaveInstanceState: ein neuer Punkt steht noch nicht in der Datenbank, daher alle Felder. */
    fun toBundle(): Bundle = Bundle().apply {
        putBoolean("isNew", isNew)
        putLong("id", point.id)
        putString("name", point.name)
        putDouble("lat", point.lat)
        putDouble("lon", point.lon)
        putString("symbol", point.symbol)
        putString("note", point.note)
        point.folderId?.let { putLong("folderId", it) }
        putBoolean("visible", point.visible)
        putLong("createdAtMillis", point.createdAtMillis)
        putString("photo", point.photo)
        putString("savedPhoto", savedPhoto)
    }

    companion object {
        fun fromBundle(b: Bundle) = PointEdit(
            point = PointEntity(
                id = b.getLong("id"),
                name = b.getString("name").orEmpty(),
                lat = b.getDouble("lat"),
                lon = b.getDouble("lon"),
                symbol = b.getString("symbol").orEmpty(),
                note = b.getString("note").orEmpty(),
                folderId = if (b.containsKey("folderId")) b.getLong("folderId") else null,
                visible = b.getBoolean("visible", true),
                createdAtMillis = b.getLong("createdAtMillis"),
                photo = b.getString("photo"),
            ),
            isNew = b.getBoolean("isNew"),
            savedPhoto = b.getString("savedPhoto"),
        )
    }
}

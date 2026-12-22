package de.ctreitges.locuscraft.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Foto-Bereich im Punkt-Bildschirm (F25): Vorschau, „Foto aufnehmen“ (Kamera-App), „Foto wählen“ (Galerie bzw.
 * Android-Fotoauswahl), „Foto entfernen“. [hint] erklärt, warum es gerade kein Foto gibt (keine Kamera, unlesbar) —
 * der Punkt lässt sich immer auch ohne Foto speichern.
 */
@Composable
fun PointPhotoSection(
    photo: File?,
    busy: Boolean,
    hint: String?,
    onTake: () -> Unit,
    onPick: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.point_photo), style = MaterialTheme.typography.titleMedium)
        if (photo != null) {
            PhotoImage(photo, maxPx = 1080, Modifier.fillMaxWidth().height(220.dp).clip(MaterialTheme.shapes.medium))
        }
        if (busy) Text(stringResource(R.string.point_photo_busy), style = MaterialTheme.typography.bodyLarge)
        hint?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        ButtonPair(
            first = { TsSecondaryButton(stringResource(R.string.point_photo_take), onTake, it, enabled = !busy) },
            second = { TsSecondaryButton(stringResource(R.string.point_photo_pick), onPick, it, enabled = !busy) },
        )
        if (photo != null) {
            TextButton(
                onClick = onRemove,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.point_photo_remove), fontSize = 18.sp) }
        }
    }
}

/** Kleines quadratisches Vorschaubild (Bibliothek). */
@Composable
fun PhotoThumb(file: File, size: Dp, modifier: Modifier = Modifier) {
    PhotoImage(file, maxPx = 256, modifier.size(size).clip(MaterialTheme.shapes.small))
}

/** Foto im Hintergrund verkleinert laden (nie das volle Bild in den Speicher); fehlt die Datei, bleibt die Fläche leer. */
@Composable
private fun PhotoImage(file: File, maxPx: Int, modifier: Modifier) {
    val bitmap by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { decodeSampled(file, maxPx) }
    }
    bitmap?.let {
        Image(it, contentDescription = stringResource(R.string.point_photo_description), contentScale = ContentScale.Crop, modifier = modifier)
    }
}

// Context7: Android „Loading large bitmaps efficiently“ — inJustDecodeBounds, dann inSampleSize (Zweierpotenz).
private fun decodeSampled(file: File, maxPx: Int): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}

package de.ctreitges.locuscraft.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.io.TrackImageFile
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.TsTopBar
import de.ctreitges.locuscraft.ui.theme.TsDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Kleiner wird die Vorschau nie; reicht die Höhe nicht (quer, große Schrift), scrollt der Bildschirm. */
private val MinPreviewHeight = 240.dp

/**
 * Vorschau „Als Bild teilen“ (F35): erst „Bild wird erstellt …“, dann das Bild so groß wie möglich, darunter Hinweise
 * und die Knöpfe „Teilen …“ (Android-Teilen) und „Schließen“. Ohne Höhen sagt ein Hinweis, warum das Profil fehlt.
 */
@Composable
fun TrackImageScreen(
    state: TrackImageState,
    onShare: (TrackImageFile) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val image = (state as? TrackImageState.Ready)?.image
    // null = lädt noch; Fehler = Datei weg oder nicht lesbar (z. B. Cache geleert, Review PR #32).
    val loaded by produceState<Result<ImageBitmap>?>(null, image?.file) {
        value = null
        val file = image?.file ?: return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching { checkNotNull(BitmapFactory.decodeFile(file.path)).asImageBitmap() }
        }
    }
    val failed = state == TrackImageState.Failed || loaded?.isFailure == true
    val status = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    Column(modifier.fillMaxSize()) {
        TsTopBar(stringResource(R.string.share_image_title), onBack = onClose, help = HelpPlace.LIBRARY)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            FillAbove(
                viewport = maxHeight,
                minTop = if (image != null && !failed) MinPreviewHeight else 0.dp,
                modifier = Modifier.verticalScroll(rememberScrollState()),
                top = {
                    val bitmap = loaded?.getOrNull()
                    when {
                        failed -> Text(
                            stringResource(R.string.share_image_failed),
                            status,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.titleLarge,
                        )
                        image == null -> Row(
                            status,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator()
                            Text(stringResource(R.string.share_image_busy), style = MaterialTheme.typography.titleLarge)
                        }
                        bitmap != null -> Image(
                            bitmap,
                            stringResource(R.string.share_image_preview, image.file.name),
                            Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                    }
                },
                bottom = {
                    if (image != null && !failed) {
                        if (!image.withProfile) {
                            Text(stringResource(R.string.share_image_no_profile), status, style = MaterialTheme.typography.bodyLarge)
                        }
                        Text(stringResource(R.string.share_image_hint), style = MaterialTheme.typography.bodyLarge)
                        TsPrimaryButton(stringResource(R.string.share_image_send), { onShare(image) }, Modifier.fillMaxWidth())
                    }
                    TsSecondaryButton(stringResource(R.string.share_image_close), onClose, Modifier.fillMaxWidth())
                },
            )
        }
    }
}

/**
 * [bottom] bekommt seine eigene Höhe, [top] den Rest von [viewport], mindestens [minTop]. In einem scrollenden Rahmen
 * bleibt so alles sichtbar, wenn es passt, und nichts wird zusammengedrückt, wenn nicht. (`weight` kennt keine
 * Mindesthöhe.)
 */
@Composable
private fun FillAbove(viewport: Dp, minTop: Dp, modifier: Modifier, top: @Composable () -> Unit, bottom: @Composable () -> Unit) {
    Layout(
        content = {
            Box(Modifier.padding(horizontal = TsDimens.screenPadding, vertical = 12.dp), Alignment.CenterStart) { top() }
            Column(
                Modifier.padding(start = TsDimens.screenPadding, end = TsDimens.screenPadding, bottom = TsDimens.screenPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { bottom() }
        },
        modifier = modifier,
    ) { (above, below), constraints ->
        val width = constraints.maxWidth
        val lower = below.measure(Constraints(minWidth = width, maxWidth = width))
        val height = maxOf(viewport.roundToPx() - lower.height, if (minTop > 0.dp) minTop.roundToPx() else above.minIntrinsicHeight(width))
        val upper = above.measure(Constraints.fixed(width, height))
        layout(width, upper.height + lower.height) {
            upper.placeRelative(0, 0)
            lower.placeRelative(0, upper.height)
        }
    }
}

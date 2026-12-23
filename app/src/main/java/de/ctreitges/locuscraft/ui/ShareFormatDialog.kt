package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.TsOutlinedButton

/**
 * Format wählen: drei große Knöpfe (bei einem Track als vierter „Bild“, F35), GPX zuerst und als einziger gefüllt (versteht fast jede App, auch Locus); KML/KMZ
 * zurückhaltend umrandet. Text mittig, auch wenn er zweizeilig umbricht (App-Prüfung F9).
 */
@Composable
fun ShareFormatDialog(onPick: (GeoFormat) -> Unit, onDismiss: () -> Unit, onImage: (() -> Unit)? = null) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.share_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                FORMATS.forEach { (format, label) ->
                    val modifier = Modifier.fillMaxWidth().heightIn(min = TsDimens.buttonHeight)
                    val text: @Composable RowScope.() -> Unit = {
                        Text(stringResource(label), fontSize = 18.sp, textAlign = TextAlign.Center)
                    }
                    if (format == GeoFormat.GPX) {
                        Button(onClick = { onPick(format) }, modifier = modifier, content = text)
                    } else {
                        TsOutlinedButton(onClick = { onPick(format) }, modifier = modifier, content = text)
                    }
                }
                if (onImage != null) {
                    TsOutlinedButton(onClick = onImage, modifier = Modifier.fillMaxWidth().heightIn(min = TsDimens.buttonHeight)) {
                        Text(stringResource(R.string.share_image), fontSize = 18.sp, textAlign = TextAlign.Center)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.point_cancel), fontSize = 18.sp) } },
    )
}

private val FORMATS = listOf(
    GeoFormat.GPX to R.string.share_gpx,
    GeoFormat.KML to R.string.share_kml,
    GeoFormat.KMZ to R.string.share_kmz,
)

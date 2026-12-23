package de.ctreitges.locuscraft.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.map.ScaleBar
import de.ctreitges.locuscraft.ui.theme.TsDimens

/** Plus und Minus übereinander, je 56 × 56. */
@Composable
internal fun ZoomButtons(onZoom: (Int) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.large,
        shadowElevation = 4.dp,
        modifier = modifier.width(TsDimens.buttonHeight),
    ) {
        Box {
            Column {
                ZoomButton(R.drawable.ic_add, stringResource(R.string.shell_zoom_in)) { onZoom(1) }
                ZoomButton(R.drawable.ic_remove, stringResource(R.string.shell_zoom_out)) { onZoom(-1) }
            }
            HorizontalDivider(Modifier.align(Alignment.Center).padding(horizontal = 12.dp))
        }
    }
}

@Composable
private fun ZoomButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(TsDimens.buttonHeight).clickable(role = Role.Button, onClick = onClick),
    ) { Icon(painterResource(icon), contentDescription = description, modifier = Modifier.size(28.dp)) }
}

/** Maßstab; [metersPerPixel] wird nur hier gelesen, damit beim Zoomen nicht der ganze Bildschirm neu entsteht. */
@Composable
internal fun MapScaleBar(metersPerPixel: () -> Double, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val bar = ScaleBar.of(metersPerPixel(), with(density) { 120.dp.toPx() }.toDouble()) ?: return
    val description = stringResource(R.string.shell_scale, bar.label)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.small)
            .padding(horizontal = 6.dp, vertical = 3.dp)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        // Feste Höhe wie bei der Quellenangabe: Die Meldung steht 1 dp darüber.
        Text(bar.label, style = fixedMapText(), color = MaterialTheme.colorScheme.onSurface, maxLines = 1, modifier = Modifier.height(16.dp))
        Box(
            Modifier.width(with(density) { bar.lengthPx.toFloat().toDp() }).height(3.dp)
                .background(MaterialTheme.colorScheme.onSurface),
        )
    }
}

/**
 * Quellenangabe „© OpenStreetMap-Mitwirkende“: feste Größe und einzeilig, auch bei großer Systemschrift — sonst deckte
 * sie das Logo von MapLibre zu (Review PR #20). Sie muss lesbar bleiben, ist aber kein Bedientext.
 */
@Composable
internal fun MapAttribution(modifier: Modifier = Modifier, text: String = stringResource(R.string.map_attribution)) {
    Text(
        text = text,
        style = fixedMapText(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = modifier
            .height(20.dp) // bleibt unter „Folgen“ (30 dp über der Unterkante)
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.small)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * Quellenangabe auf der Karte; Tippen zeigt den vollen Wortlaut (K20), dazu [fromFile], was die Kartendatei selbst nennt.
 * Die Schrift ist klein, die Trefferfläche nicht.
 */
@Composable
internal fun MapSources(text: String, modifier: Modifier = Modifier, fromFile: String? = null) {
    var open by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(R.string.shell2_sources_open)
    Box(
        contentAlignment = Alignment.BottomStart,
        modifier = modifier.heightIn(min = TsDimens.minTouch).clickable(onClickLabel = label, role = Role.Button) { open = true },
    ) { MapAttribution(Modifier.padding(bottom = 5.dp), text) }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.base_message_close)) } },
            title = { Text(stringResource(R.string.shell2_sources_title)) },
            text = {
                Text(
                    listOfNotNull(stringResource(R.string.library_attribution), fromFile?.let { stringResource(R.string.fixes5_file_sources, it) }).joinToString("\n\n"),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
        )
    }
}

/** 12 dp Schrift, 16 dp Zeile: Teil der Karte, wächst nicht mit der Systemschrift. */
@Composable
private fun fixedMapText(): TextStyle = with(LocalDensity.current) {
    MaterialTheme.typography.labelMedium.copy(fontSize = 12.dp.toSp(), lineHeight = 16.dp.toSp())
}

/** Dunkler Verlauf hinter der Statusleiste, damit deren weiße Symbole auf heller Karte lesbar bleiben. */
@Composable
internal fun StatusBarShade(statusBar: Dp, modifier: Modifier = Modifier) {
    if (statusBar <= 0.dp) return
    val height = statusBar + 24.dp
    val dark = MaterialTheme.colorScheme.background.copy(alpha = 0.8f)
    val brush = Brush.verticalGradient(0f to dark, statusBar / height to dark, 1f to dark.copy(alpha = 0f))
    Box(modifier.fillMaxWidth().height(height).background(brush))
}

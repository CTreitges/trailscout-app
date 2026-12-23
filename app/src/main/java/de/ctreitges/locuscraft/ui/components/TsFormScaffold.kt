package de.ctreitges.locuscraft.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.ui.theme.TsDimens

/**
 * Darunter (Querformat mit Tastatur) blieben neben festen Knöpfen kaum Felder übrig: Dann scrollen die Knöpfe mit.
 * Wächst mit der Schrift: 360 dp bei 100 %, 480 dp bei 200 %.
 */
private fun minHeightForFixedButtons(fontScale: Float) = 240.dp + 120.dp * fontScale

private val ButtonGap = 12.dp

/**
 * Gerüst für Formulare: [TsTopBar], scrollender [content], darunter fest „Abbrechen“ links und [saveLabel] rechts —
 * auch bei offener Tastatur sichtbar. Passen beide Knöpfe nicht nebeneinander (lange Texte, große Schrift), stehen sie
 * untereinander, die Hauptaktion oben. [modifier] trägt den Abstand des äußeren `Scaffold` (`Modifier.padding(padding)`).
 */
@Composable
fun TsFormScaffold(
    title: String,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    saveLabel: String = stringResource(R.string.base_save),
    cancelLabel: String = stringResource(R.string.base_cancel),
    saveEnabled: Boolean = true,
    help: HelpPlace? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var fixedButtons by remember { mutableStateOf(true) }
    val density = LocalDensity.current
    // Höhe über onSizeChanged statt BoxWithConstraints: Dessen Inhalt entsteht erst beim Messen, ein Fokus-Aufruf des
    // Bildschirms im ersten LaunchedEffect träfe dann ein Feld, das es noch nicht gibt (Absturz).
    Column(
        modifier.fillMaxSize().tsImePadding().onSizeChanged { size ->
            fixedButtons = with(density) { size.height.toDp() } >= minHeightForFixedButtons(density.fontScale)
        },
    ) {
        TsTopBar(title, onBack = onCancel, help = help, action = action)
        // Der Inhalt bleibt in beiden Fällen an derselben Stelle: Sonst verlöre das Feld beim Öffnen der Tastatur den Fokus.
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(TsDimens.itemSpacing),
                content = content,
            )
            if (!fixedButtons) FormButtons(saveLabel, cancelLabel, saveEnabled, onSave, onCancel)
        }
        if (fixedButtons) {
            HorizontalDivider()
            FormButtons(saveLabel, cancelLabel, saveEnabled, onSave, onCancel)
        }
    }
}

@Composable
private fun FormButtons(saveLabel: String, cancelLabel: String, saveEnabled: Boolean, onSave: () -> Unit, onCancel: () -> Unit) {
    Layout(
        content = {
            TsSecondaryButton(cancelLabel, onCancel)
            TsPrimaryButton(saveLabel, onSave, enabled = saveEnabled)
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding, vertical = 12.dp),
    ) { (cancel, save), constraints ->
        val width = constraints.maxWidth
        val gap = ButtonGap.roundToPx()
        val cancelNeeds = cancel.maxIntrinsicWidth(Constraints.Infinity)
        val saveNeeds = save.maxIntrinsicWidth(Constraints.Infinity)
        if (cancelNeeds + gap + saveNeeds <= width) {
            // Gleich breit, außer ein Text braucht mehr als die Hälfte.
            val saveWidth = ((width - gap) / 2).coerceIn(saveNeeds, width - gap - cancelNeeds)
            val height = maxOf(cancel.minIntrinsicHeight(width - gap - saveWidth), save.minIntrinsicHeight(saveWidth))
            val left = cancel.measure(Constraints.fixed(width - gap - saveWidth, height))
            val right = save.measure(Constraints.fixed(saveWidth, height))
            layout(width, height) {
                left.placeRelative(0, 0)
                right.placeRelative(width - saveWidth, 0)
            }
        } else {
            val full = Constraints(minWidth = width, maxWidth = width)
            val top = save.measure(full)
            val bottom = cancel.measure(full)
            layout(width, top.height + gap + bottom.height) {
                top.placeRelative(0, 0)
                bottom.placeRelative(0, top.height + gap)
            }
        }
    }
}

package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.ui.theme.TsDimens

/** Ab dieser Schriftgröße gelten die Maße für große Schrift (map-screen.md §1 und §4). */
internal const val LARGE_FONT_SCALE = 1.5f

/** Zu lange Wörter mit Trennstrich umbrechen statt kürzen oder mitten im Wort abschneiden. */
internal fun TextStyle.hyphenated() =
    copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph, localeList = LocaleList("de"))

/**
 * Das Menü über der Karte. Ein Tipp auf einen Eintrag schließt es und ruft [onPick]; Zurück-Taste, Wischen und
 * „Schließen“ rufen nur [onDismiss]. „Notfall“ steht im Kopf, in jeder Gruppe zu sehen. [blocked]: Eintrag → Grund, warum er gerade nicht geht.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolboxSheet(blocked: Map<MenuEntry, Int>, onPick: (MenuEntry) -> Unit, onEmergency: () -> Unit, onDismiss: () -> Unit) {
    MenuSheet(onDismiss) {
        ToolboxContent(blocked, onPick = { onDismiss(); onPick(it) }, onEmergency = { onDismiss(); onEmergency() }, onClose = onDismiss)
    }
}

/** Blatt mit wenigen Optionen, die gewählte ist markiert (Kartendrehung, Karte wählen). */
@Composable
fun ChoiceSheet(title: String, options: List<ChoiceOption>, onDismiss: () -> Unit) {
    MenuSheet(onDismiss) { ChoiceContent(title, options, onDismiss) }
}

/** [selected] = null: kein Zustand, sondern ein Weg woandershin („Karte hinzufügen …“). */
class ChoiceOption(val label: String, val selected: Boolean?, val onPick: () -> Unit)

// Material 3 ModalBottomSheet: skipPartiallyExpanded, damit das Blatt gleich ganz offen ist.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MenuSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainer,
        contentColor = colors.onSurface,
        dragHandle = { Box(Modifier.padding(top = 10.dp).size(width = 32.dp, height = 4.dp).background(colors.outline, CircleShape)) },
    ) { content() }
}

@Composable
internal fun SheetHeader(title: String, onClose: () -> Unit, action: @Composable () -> Unit = {}) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = TsDimens.screenPadding, end = 8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
        action()
        TextButton(onClick = onClose, modifier = Modifier.heightIn(min = TsDimens.minTouch)) {
            Text(stringResource(R.string.base_message_close))
        }
    }
}

@Composable
private fun EmergencyButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer),
        modifier = modifier.heightIn(min = TsDimens.minTouch),
    ) {
        Icon(painterResource(R.drawable.ic_ts_emergency), contentDescription = null, tint = Color.Unspecified, modifier = Modifier.size(24.dp))
        Text(stringResource(R.string.safe_title), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Inhalt des Menüs: links die Gruppen, rechts die Einträge der gewählten. Beginnt immer mit „Unterwegs“. */
@Composable
internal fun ToolboxContent(blocked: Map<MenuEntry, Int>, onPick: (MenuEntry) -> Unit, onEmergency: () -> Unit, onClose: () -> Unit) {
    var group by remember { mutableStateOf(MenuGroup.GO) }
    val large = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    // Feste Höhe, damit beim Wechsel der Gruppe nichts springt; auf niedrigen Bildschirmen begrenzt das Blatt sie.
    Column(Modifier.fillMaxWidth().height(SHEET_HEIGHT)) {
        SheetHeader(stringResource(R.string.shell_menu), onClose) { if (!large) EmergencyButton(onEmergency) }
        // Bei großer Schrift passen drei Wörter nicht nebeneinander: eigene Zeile.
        if (large) EmergencyButton(onEmergency, Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding).padding(bottom = 4.dp))
        Row(Modifier.weight(1f)) {
            val groupScroll = rememberScrollState()
            Column(
                Modifier.width(if (large) 146.dp else 104.dp).fillMaxHeight().scrollbar(groupScroll)
                    .verticalScroll(groupScroll).selectableGroup(),
            ) {
                MenuGroup.entries.forEach { GroupTab(it, selected = it == group) { group = it } }
            }
            // Je Gruppe eine eigene Rollposition: Eine neue Gruppe beginnt oben.
            val entryScroll = remember(group) { ScrollState(0) }
            Column(
                Modifier.weight(1f).fillMaxHeight().testTag(MENU_ENTRIES_TAG).scrollbar(entryScroll).verticalScroll(entryScroll),
            ) {
                MenuEntry.entries.filter { it.group == group }.forEach { entry ->
                    EntryRow(entry, blocked[entry], large) { onPick(entry) }
                }
            }
        }
    }
}

@Composable
private fun GroupTab(group: MenuGroup, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp)
            .background(if (selected) colors.primaryContainer else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
    ) {
        Icon(painterResource(group.icon), contentDescription = null, tint = Color.Unspecified, modifier = Modifier.size(28.dp))
        Text(
            stringResource(group.label),
            style = MaterialTheme.typography.labelMedium.hyphenated(),
            color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            fontWeight = if (selected) FontWeight.Bold else null,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun EntryRow(entry: MenuEntry, blockedReason: Int?, large: Boolean, onClick: () -> Unit) {
    val enabled = blockedReason == null
    // Eigene Zeichen haben feste Farben: Ausgegrautes über die Deckkraft, der Grund bleibt voll lesbar.
    val fade = Modifier.alpha(if (enabled) 1f else BLOCKED_ALPHA)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (large) 10.dp else 16.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (large) 10.dp else 16.dp, vertical = 8.dp),
    ) {
        Icon(painterResource(entry.icon), contentDescription = null, tint = Color.Unspecified, modifier = fade.size(if (large) 28.dp else 32.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(entry.label), style = MaterialTheme.typography.bodyLarge.hyphenated(), modifier = fade)
            if (blockedReason != null) {
                Text(stringResource(blockedReason), style = MaterialTheme.typography.bodyMedium.hyphenated(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun ChoiceContent(title: String, options: List<ChoiceOption>, onClose: () -> Unit) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        SheetHeader(title, onClose)
        Column(Modifier.weight(1f, fill = false).scrollbar(scroll).verticalScroll(scroll).selectableGroup()) {
            options.forEach { option ->
                val pick = { onClose(); option.onPick() }
                val row = Modifier.fillMaxWidth().heightIn(min = TsDimens.heroButtonHeight)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = (
                        if (option.selected == null) row.clickable(role = Role.Button, onClick = pick)
                        else row.selectable(selected = option.selected, role = Role.RadioButton, onClick = pick)
                        ).padding(horizontal = TsDimens.screenPadding, vertical = 8.dp),
                ) {
                    if (option.selected != null) {
                        RadioButton(selected = option.selected, onClick = null)
                    } else {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                    Text(option.label, style = MaterialTheme.typography.bodyLarge.hyphenated(), modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** Rolleiste am rechten Rand, dauerhaft sichtbar, solange etwas außerhalb des Bildes liegt. Vor `verticalScroll` setzen. */
@Composable
internal fun Modifier.scrollbar(state: ScrollState): Modifier {
    val color = MaterialTheme.colorScheme.outline
    return drawWithContent {
        drawContent()
        if (state.maxValue in 1 until Int.MAX_VALUE) {
            val total = size.height + state.maxValue
            val bar = Size(4.dp.toPx(), size.height * size.height / total)
            val top = size.height * state.value / total
            drawRoundRect(color, Offset(size.width - bar.width - 2.dp.toPx(), top), bar, CornerRadius(bar.width / 2))
        }
    }
}

private val SHEET_HEIGHT = 498.dp
internal const val BLOCKED_ALPHA = 0.5f
internal const val MENU_ENTRIES_TAG = "menu_entries"

package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.coordinates.CoordinateFormat
import de.ctreitges.locuscraft.coordinates.CoordinateStyle
import de.ctreitges.locuscraft.guide.VoiceStatus
import de.ctreitges.locuscraft.settings.AppSettings
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.tsButtonColors

/**
 * Die Einstellungen für alle Bildschirme: wer Koordinaten zeigt oder die Navigation darstellt, liest hier. Die Activity
 * stellt die gespeicherten Werte bereit; ohne Anbieter (Oberflächen-Tests) gelten die Vorgaben.
 */
// Context7: Compose „Locally scoped data with CompositionLocal“ — staticCompositionLocalOf + CompositionLocalProvider.
val LocalAppSettings = staticCompositionLocalOf { AppSettings() }

/** Beispiel in den Auswahlzeilen: Gipfel der Hohen Acht, damit der Unterschied der Formate sichtbar ist. */
private val SAMPLE = GeoPoint(50.38611, 7.01111)

// Context7: Compose Accessibility „API defaults“ — Klick auf die ganze Zeile (Modifier.toggleable/selectable mit Role),
// Switch/RadioButton selbst mit onCheckedChange = null bzw. onClick = null.
/** Seite „Anzeige“: Koordinatenformat, drei große Auswahlzeilen mit Beispiel. Jede Änderung wird sofort gespeichert. */
internal fun LazyListScope.coordinatesSection(settings: AppSettings, onChange: (AppSettings) -> Unit) {
    item(key = "coordinates-title") {
        SectionTitle(R.string.settings_coordinates, R.string.settings_coordinates_hint)
    }
    item(key = "coordinates-options") {
        Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(TsDimens.itemSpacing)) {
            CoordinateStyle.entries.forEach { style ->
                StyleRow(style, selected = settings.coordinates == style) { onChange(settings.copy(coordinates = style)) }
            }
        }
    }
}

/** Seite „Navigation“: Ansagen (Schalter und Test-Ansage) und „Bildschirm an während Navigation“. */
internal fun LazyListScope.navigationSection(
    settings: AppSettings,
    voiceStatus: VoiceStatus?,
    onChange: (AppSettings) -> Unit,
    onTestVoice: () -> Unit,
) {
    item(key = "voice-title") { SectionTitle(R.string.settings_voice, null) }
    item(key = "voice-switch") {
        SwitchRow(R.string.settings_voice_switch, R.string.settings_voice_switch_hint, settings.voice) {
            onChange(settings.copy(voice = it))
        }
    }
    item(key = "voice-test") {
        Column(modifier = Modifier.padding(horizontal = TsDimens.screenPadding)) {
            Button(
                onClick = onTestVoice,
                colors = tsButtonColors(),
                modifier = Modifier.fillMaxWidth().heightIn(min = TsDimens.buttonHeight),
            ) {
                Text(stringResource(R.string.settings_voice_test), fontSize = 20.sp)
            }
            val status = when (voiceStatus) {
                null -> null
                VoiceStatus.MISSING -> R.string.nav_voice_missing
                VoiceStatus.STARTING -> R.string.settings_voice_test_starting
                VoiceStatus.READY -> R.string.settings_voice_test_done
            }
            status?.let {
                Text(
                    stringResource(it),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (voiceStatus == VoiceStatus.MISSING) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
    item(key = "screen-title") { SectionTitle(R.string.settings_screen, null) }
    item(key = "screen-switch") {
        SwitchRow(R.string.settings_keep_screen_on, R.string.settings_keep_screen_on_hint, settings.keepScreenOn) {
            onChange(settings.copy(keepScreenOn = it))
        }
    }
}

/** Seite „Aufzeichnung“: „Bildschirm an während der Aufzeichnung“. */
internal fun LazyListScope.recordingSection(settings: AppSettings, onChange: (AppSettings) -> Unit) {
    item(key = "screen-recording-switch") {
        SwitchRow(R.string.set_recording_screen_on, R.string.set_recording_screen_on_hint, settings.keepScreenOnRecording) {
            onChange(settings.copy(keepScreenOnRecording = it))
        }
    }
}

@Composable
private fun SectionTitle(title: Int, hint: Int?) {
    Column(modifier = Modifier.padding(start = TsDimens.screenPadding, end = TsDimens.screenPadding, top = 16.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        hint?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp)) }
    }
}

internal fun styleName(style: CoordinateStyle) = when (style) {
    CoordinateStyle.DECIMAL -> R.string.settings_coordinates_decimal
    CoordinateStyle.DEGREES_MINUTES -> R.string.settings_coordinates_dm
    CoordinateStyle.DEGREES_MINUTES_SECONDS -> R.string.settings_coordinates_dms
}

@Composable
private fun StyleRow(style: CoordinateStyle, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
        border = if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
    ) {
        Row(modifier = Modifier.padding(TsDimens.cardPadding).heightIn(min = TsDimens.buttonHeight), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = null)
            Column(modifier = Modifier.padding(start = 16.dp).weight(1f)) {
                Text(stringResource(styleName(style)), style = MaterialTheme.typography.titleLarge, fontWeight = if (selected) FontWeight.Bold else null)
                Text(CoordinateFormat.line(SAMPLE, style), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
internal fun SwitchRow(title: Int, hint: Int, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding)
            .alpha(if (enabled) 1f else BLOCKED_ALPHA)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    ) {
        Row(modifier = Modifier.padding(TsDimens.cardPadding).heightIn(min = TsDimens.buttonHeight), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(hint), style = MaterialTheme.typography.bodyLarge)
            }
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}

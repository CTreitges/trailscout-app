package de.ctreitges.locuscraft.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.coordinates.CoordinateFormat
import de.ctreitges.locuscraft.coordinates.CoordinateStyle
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.share.LocationShare
import de.ctreitges.locuscraft.ui.components.TsHelpIcon
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import kotlinx.coroutines.delay
import de.ctreitges.locuscraft.ui.theme.TsDimens

private const val TICK_MS = 1_000L

/** Ab so vielen Minuten seit der Messung warnen Bildschirm und Teilen-Text. */
const val OLD_FIX_MINUTES = 2L

/** Ungenauer als so viele Meter: Warnung im geteilten Text. */
private const val EXACT_M = 200f

internal fun isOld(fix: LocationFix, nowMillis: Long) = LocationShare.ageMinutes(fix, nowMillis) >= OLD_FIX_MINUTES

/**
 * „Standort teilen“ als Auswahl „Teilen mit …“ (Android-Sharesheet) mit reinem Text — SMS, Messenger, Mail.
 * Der eigene Import-Bildschirm nimmt nur Dateien an und erscheint bei Text nicht.
 */
// Context7: Android „Send simple data to other apps“ (developer.android.com/training/sharing/send) — ACTION_SEND mit
// EXTRA_TEXT, type text/plain, Intent.createChooser; EXTRA_TITLE für die Vorschau im Sharesheet (ab Android 10);
// Intent-Referenz EXTRA_AUTO_LAUNCH_SINGLE_CHOICE (ACTION_CHOOSER, API 29).
fun shareLocationIntent(context: Context, fix: LocationFix, style: CoordinateStyle = CoordinateStyle.DECIMAL): Intent {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, locationText(context, fix, style))
        putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.share_location_subject))
        putExtra(Intent.EXTRA_TITLE, context.getString(R.string.share_location_subject))
    }
    // Auswahl auch bei nur einer passenden App: Der Standort geht nie ohne Wahl an eine App, die Vorschau zeigt den Text.
    return Intent.createChooser(send, context.getString(R.string.share_location_chooser))
        .putExtra(Intent.EXTRA_AUTO_LAUNCH_SINGLE_CHOICE, false)
}

/**
 * Der Standort als Text für andere Apps: Koordinaten, Genauigkeit, Uhrzeit und Kartenlinks. Ein alter oder nur
 * ungefährer Standort beginnt mit der Warnung, denn der Empfänger sieht den Bildschirm nicht.
 */
internal fun locationText(
    context: Context,
    fix: LocationFix,
    style: CoordinateStyle,
    nowMillis: Long = System.currentTimeMillis(),
): String {
    val text = LocationShare.text(
        fix,
        template = context.getString(R.string.share_location_text),
        unknownAccuracy = context.getString(R.string.share_location_unknown_accuracy),
        style = style,
    )
    val warnings = listOfNotNull(
        if (isOld(fix, nowMillis)) context.getString(R.string.safe_text_old, LocationShare.time(fix.timeMillis)) else null,
        if ((fix.accuracyM ?: 0f) > EXACT_M) context.getString(R.string.safe_text_approximate) else null,
    )
    return (warnings + text).joinToString("\n")
}

/**
 * „Mein Standort“: Koordinaten groß zum Vorlesen (z. B. am Telefon), darunter Grad/Minuten,
 * Genauigkeit und Uhrzeit der Messung; alte Position rot markiert. Ohne Position: der Grund (Suche, nicht erlaubt, ausgeschaltet)
 * und der Weg zur Abhilfe.
 */
@Composable
fun LocationShareScreen(
    fix: () -> LocationFix?,
    hasPermission: Boolean,
    onShare: (LocationFix) -> Unit,
    onAllowLocation: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    denied: Boolean = false,
    onOpenAppSettings: () -> Unit = {},
    locationOn: Boolean = true,
    onLocationSettings: () -> Unit = {},
) {
    val nowMillis = currentMillis() // vor fix(): erst der Takt liest die nächste Messung
    val shown = fix()
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = TsDimens.screenPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.share_location_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            TsHelpIcon(HelpPlace.PROBLEM)
        }
        if (hasPermission && !locationOn) LocationOffBox(onLocationSettings)
        if (shown != null) {
            LocationValues(shown, nowMillis)
            TsPrimaryButton(stringResource(R.string.share_location_send), { onShare(shown) }, Modifier.fillMaxWidth())
            Text(stringResource(R.string.share_location_hint), style = MaterialTheme.typography.bodyLarge)
        } else if (!hasPermission) {
            LocationPermissionBox(denied, onAllowLocation, onOpenAppSettings)
        } else if (locationOn) {
            LocationSearching()
        }
        TsSecondaryButton(stringResource(R.string.coordinates_close), onClose, Modifier.fillMaxWidth())
    }
}

/** Die Uhrzeit; zeichnet den Aufrufer jede Sekunde neu, damit er neue Messungen und das Alter der Position zeigt. */
@Composable
internal fun currentMillis(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(TICK_MS)
            value = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
internal fun LocationSearching() {
    Text(
        stringResource(R.string.share_location_searching),
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Die Position zum Vorlesen: Koordinaten groß, Genauigkeit und Uhrzeit; ab [OLD_FIX_MINUTES] mit Warnung. */
@Composable
internal fun LocationValues(fix: LocationFix, nowMillis: Long) {
    val big = MaterialTheme.typography.displaySmall.copy(fontSize = 40.sp, fontWeight = FontWeight.Bold)
    val style = LocalAppSettings.current.coordinates
    Text(CoordinateFormat.latitude(fix.point, style), style = big)
    Text(CoordinateFormat.longitude(fix.point, style), style = big)
    Text(CoordinateFormat.secondLine(fix.point, style), fontSize = 22.sp)
    val unknown = stringResource(R.string.share_location_unknown_accuracy)
    Text(stringResource(R.string.share_location_accuracy, LocationShare.accuracy(fix.accuracyM, unknown)), fontSize = 20.sp)
    Text(stringResource(R.string.share_location_time, LocationShare.time(fix.timeMillis)), fontSize = 20.sp)
    val age = LocationShare.ageMinutes(fix, nowMillis)
    if (isOld(fix, nowMillis)) {
        Text(
            stringResource(R.string.share_location_old, age),
            fontSize = 20.sp,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

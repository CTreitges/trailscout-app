package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton

internal class PermissionHelp(@param:StringRes val text: Int, @param:StringRes val button: Int, val onClick: () -> Unit)

/**
 * Ohne Standort-Erlaubnis: der Grund und der Knopf, der wirklich hilft. Nach einer Ablehnung ([denied]) zeigt Android oft
 * keinen Dialog mehr, „Standort erlauben“ bliebe ohne Wirkung; dann führt der Weg in die Einstellungen (Audit S4).
 */
internal fun permissionHelp(denied: Boolean, onAllowLocation: () -> Unit, onOpenAppSettings: () -> Unit) =
    if (denied) {
        PermissionHelp(R.string.location_denied, R.string.location_open_settings, onOpenAppSettings)
    } else {
        PermissionHelp(R.string.share_location_no_permission, R.string.share_location_allow, onAllowLocation)
    }

/** [permissionHelp] als Text und Knopf. */
@Composable
fun LocationPermissionBox(denied: Boolean, onAllowLocation: () -> Unit, onOpenAppSettings: () -> Unit) {
    val help = permissionHelp(denied, onAllowLocation, onOpenAppSettings)
    LocationProblem(stringResource(help.text), stringResource(help.button), help.onClick)
}

/** Nur der ungefähre Standort ist erlaubt: Warten auf GPS hilft nicht. Gleicher Hinweis wie auf der großen Anzeige. */
@Composable
fun ApproximateOnlyBox(onAllowPrecise: () -> Unit) {
    LocationProblem(stringResource(R.string.ride_approximate_only), stringResource(R.string.ride_allow_precise), onAllowPrecise)
}

/** Der Standort ist am Handy ausgeschaltet: Warten auf GPS hilft nicht. */
@Composable
fun LocationOffBox(onLocationSettings: () -> Unit) {
    LocationProblem(stringResource(R.string.rec_location_off), stringResource(R.string.rec_action_location_on), onLocationSettings)
}

@Composable
private fun LocationProblem(text: String, button: String, onClick: () -> Unit) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    TsPrimaryButton(button, onClick, Modifier.fillMaxWidth())
}

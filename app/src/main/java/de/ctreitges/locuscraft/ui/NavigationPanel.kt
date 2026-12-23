package de.ctreitges.locuscraft.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavFormat
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.guide.NavigationReplace
import de.ctreitges.locuscraft.guide.VoiceStatus
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.routing.TurnCommand
import de.ctreitges.locuscraft.ui.components.TsHelpButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.ts

/**
 * Abbiege-Karte ganz oben, solange geführt wird, auch beim Planen und mit einem Ziel: Symbol, Entfernung, Handlung bzw.
 * Warnung. Abweichung und fehlendes GPS kommen mit Symbol, Text und Warnfläche (nie nur Farbe); Zustandswechsel liest der
 * Vorleser vor, die laufende Entfernung nicht (sie ändert sich jede Sekunde). Solange geführt wird, bleibt der Bildschirm
 * an (Einstellung, Vorgabe an). Die Fläche reicht hinter die Statusleiste ([top]).
 */
@Composable
internal fun TurnCard(state: NavState, onClose: () -> Unit, modifier: Modifier = Modifier, top: Dp = 0.dp) {
    val view = state.view
    if (LocalAppSettings.current.keepScreenOn && !view.finished) KeepScreenOn()
    val back = view.beeline?.let {
        stringResource(if (view.isTrack) R.string.nav_back_track_hint else R.string.nav_back_hint, NavFormat.beeline(it.distanceM, it.bearingDeg))
    }
    val turn = view.nextTurn
    // Reihenfolge: angekommen, kein GPS, warten, neu rechnen, abseits, nächste Abbiegung, sonst der Linie folgen.
    val head = when {
        view.finished -> Headline(R.drawable.ic_flag, stringResource(if (view.isTrack) R.string.nav_track_end else R.string.nav_arrived))
        state.noGps -> Headline(R.drawable.ic_warning, stringResource(R.string.nav_no_gps), warning = true)
        view.waitingForFix -> Headline(R.drawable.ic_navigation, stringResource(R.string.nav_waiting_gps))
        view.rerouting -> Headline(R.drawable.ic_route, stringResource(R.string.nav_rerouting), warning = true)
        // Abstand und Luftlinie ändern sich je Fix: nicht vorlesen lassen (die Sprachausgabe meldet das Verlassen).
        view.off -> Headline(
            R.drawable.ic_warning,
            stringResource(if (view.isTrack) R.string.nav_track_left else R.string.nav_off_route, NavFormat.turnDistance(view.offsetM)),
            back,
            warning = true,
            live = false,
        )
        turn != null -> Headline(turnIcon(turn.hint.command), NavFormat.turnDistance(turn.distanceM), turn.label, distance = true)
        else -> Headline(R.drawable.ic_straight, stringResource(if (view.isTrack) R.string.nav_on_track else R.string.nav_follow_line))
    }
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (head.warning) MaterialTheme.ts.warningContainer else colors.primaryContainer,
        contentColor = if (head.warning) MaterialTheme.ts.onWarningContainer else colors.onPrimaryContainer,
        modifier = modifier.fillMaxWidth().testTag(TURN_CARD_TAG),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(top = top).heightIn(min = 71.dp).padding(horizontal = TsDimens.screenPadding, vertical = 4.dp),
        ) {
            Icon(painterResource(head.icon), contentDescription = null, modifier = Modifier.size(48.dp))
            HeadlineText(head, stringResource(R.string.nav_new_route).takeIf { view.newRoute && !view.finished && !state.noGps }, Modifier.weight(1f))
            if (view.finished) {
                TextButton(
                    onClick = onClose,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.onPrimaryContainer),
                    modifier = Modifier.heightIn(min = TsDimens.buttonHeight),
                ) { Text(stringResource(R.string.nav_close), style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
}

/** Was die Abbiege-Karte sagt; [distance] = [big] ist die Entfernung zur Abbiegung, [live] = Wechsel vorlesen. */
private class Headline(
    @param:DrawableRes val icon: Int,
    val big: String,
    val small: String? = null,
    val warning: Boolean = false,
    val distance: Boolean = false,
    val live: Boolean = true,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeadlineText(head: Headline, note: String?, modifier: Modifier) {
    val announced = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val type = MaterialTheme.typography
    Column(modifier) {
        // „Neue Route ab hier“ steht neben der Entfernung, damit die Karte darunter nicht springt.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(
                head.big,
                style = if (head.distance) type.headlineMedium.copy(lineHeight = 34.sp) else type.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = if (head.distance || !head.live) Modifier else announced,
            )
            note?.let { Text(it, style = type.labelMedium, modifier = announced) }
        }
        head.small?.let { Text(it, style = type.titleMedium, modifier = if (head.distance) announced else Modifier) }
    }
}

/** „noch 7,9 km · 2 h 05“. Ohne frische Position stimmt die Zahl nicht mehr, dann steht dort ein Strich. */
@Composable
internal fun RestText(state: NavState, withTime: Boolean) {
    val style = MaterialTheme.typography.titleMedium
    if (state.noGps || state.view.waitingForFix) {
        val spoken = stringResource(R.string.panel_rest_unknown_spoken)
        Text(stringResource(R.string.panel_rest_unknown), style = style, modifier = Modifier.semantics { contentDescription = spoken })
    } else {
        val seconds = state.view.remainingS.takeIf { withTime }
        Text(stringResource(R.string.panel_rest, NavFormat.remaining(state.view.remainingM, seconds)), style = style)
    }
}

/** Aufgeklappte Restzeile: welcher Track, Ansagen an oder aus, Navigation beenden mit Rückfrage. */
@Composable
internal fun NavigationDetails(navigation: NavigationUi, scrolls: Boolean = true) {
    val voice = LocalAppSettings.current.voice
    var asking by rememberSaveable { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = TsDimens.screenPadding, vertical = 12.dp)) {
            Column(if (scrolls) Modifier.weight(1f, fill = false).panelScroll() else Modifier) {
                if (navigation.state.view.isTrack) {
                    Text(
                        stringResource(R.string.nav_track_title, navigation.state.view.title.orEmpty()),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().toggleable(voice, role = Role.Switch, onValueChange = navigation.onVoice)
                        .heightIn(min = TsDimens.buttonHeight),
                ) {
                    Text(stringResource(R.string.panel_voice), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Switch(checked = voice, onCheckedChange = null)
                }
                if (voice && navigation.state.voice == VoiceStatus.MISSING) {
                    Text(stringResource(R.string.nav_voice_missing), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.ts.warning)
                }
                TsHelpButton(HelpPlace.NAVIGATION, Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(8.dp))
            TsSecondaryButton(stringResource(R.string.panel_nav_stop), { asking = true }, Modifier.fillMaxWidth(), icon = R.drawable.ic_close)
        }
    }
    if (asking) {
        EndDialog(
            title = stringResource(R.string.panel_nav_stop_title),
            text = stringResource(R.string.panel_nav_stop_text),
            keepLabel = stringResource(R.string.panel_nav_keep),
            endLabel = stringResource(R.string.panel_nav_stop),
            onKeep = { asking = false },
            onEnd = {
                asking = false
                navigation.onStop()
            },
        )
    }
}

/** Rückfrage, bevor ein neues Ziel die laufende Navigation ablöst; bei Nein führt die alte weiter. */
@Composable
internal fun NavigationReplaceDialog(replace: NavigationReplace) {
    if (replace.asking == null) return
    EndDialog(
        title = stringResource(R.string.panel_nav_replace_title),
        text = stringResource(R.string.panel_nav_replace_text),
        keepLabel = stringResource(R.string.panel_nav_keep),
        endLabel = stringResource(R.string.panel_nav_replace),
        onKeep = replace::keep,
        onEnd = replace::confirm,
    )
}

internal const val TURN_CARD_TAG = "turn_card"

/** Symbol zur Handlung; Kreisverkehr und Ausfahrten mit eigenem Zeichen, Unbekanntes als „geradeaus“. */
@DrawableRes
fun turnIcon(command: TurnCommand): Int = when (command) {
    TurnCommand.LEFT -> R.drawable.ic_turn_left
    TurnCommand.RIGHT -> R.drawable.ic_turn_right
    TurnCommand.SLIGHT_LEFT -> R.drawable.ic_turn_slight_left
    TurnCommand.SLIGHT_RIGHT -> R.drawable.ic_turn_slight_right
    TurnCommand.SHARP_LEFT -> R.drawable.ic_turn_sharp_left
    TurnCommand.SHARP_RIGHT -> R.drawable.ic_turn_sharp_right
    TurnCommand.KEEP_LEFT, TurnCommand.EXIT_LEFT -> R.drawable.ic_fork_left
    TurnCommand.KEEP_RIGHT, TurnCommand.EXIT_RIGHT -> R.drawable.ic_fork_right
    TurnCommand.U_TURN -> R.drawable.ic_u_turn_left
    TurnCommand.ROUNDABOUT -> R.drawable.ic_roundabout_right
    TurnCommand.END -> R.drawable.ic_flag
    TurnCommand.STRAIGHT, TurnCommand.BEELINE, TurnCommand.OFF_ROUTE, TurnCommand.OTHER -> R.drawable.ic_straight
}

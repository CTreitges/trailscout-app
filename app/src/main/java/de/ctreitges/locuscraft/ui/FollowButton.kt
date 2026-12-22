package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.ui.theme.TsDimens

/** Die drei Zustände des Folgen-Knopfs (map-screen.md §3). */
enum class FollowState { OFF, FOLLOWING, SEARCHING }

/**
 * [waiting]: Das erste Folgen nach dem Start wartet noch auf eine Position; der Knopf sagt dann schon, dass die Karte
 * folgen wird. Ohne Erlaubnis ([allowed]) kommt keine Position, also wird auch keine gesucht.
 */
fun followState(following: Boolean, waiting: Boolean, fix: FixState, allowed: Boolean): FollowState = when {
    !allowed || (!following && !waiting) -> FollowState.OFF
    following && fix == FixState.FRESH -> FollowState.FOLLOWING
    else -> FollowState.SEARCHING
}

/** Was ein Tipp auf den Folgen-Knopf auslöst. */
enum class FollowTap { ASK_PERMISSION, STOP, FOLLOW, SEARCH }

/** Ein zweiter Tipp beendet das Folgen, auch solange noch GPS gesucht wird (map-screen.md, Abschnitt 3). */
fun followTap(allowed: Boolean, state: FollowState, fix: FixState): FollowTap = when {
    !allowed -> FollowTap.ASK_PERMISSION
    state != FollowState.OFF -> FollowTap.STOP
    fix == FixState.FRESH -> FollowTap.FOLLOW
    else -> FollowTap.SEARCH
}

/** Folgen-Knopf auf der Karte: Form und Fläche zeigen den Zustand, nicht nur die Farbe. */
@Composable
internal fun FollowButton(state: FollowState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val name = stringResource(R.string.shell_follow)
    val (icon, stateText) = when (state) {
        FollowState.OFF -> R.drawable.ic_ts_follow_off to R.string.shell_follow_off
        FollowState.FOLLOWING -> R.drawable.ic_ts_follow to R.string.shell_follow_on
        FollowState.SEARCHING -> R.drawable.ic_ts_follow_wait to R.string.shell_follow_wait
    }
    val spoken = stringResource(stateText)
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = if (state == FollowState.FOLLOWING) colors.primaryContainer else colors.surfaceContainer,
        shadowElevation = 4.dp,
        modifier = modifier.size(TsDimens.buttonHeight).semantics {
            role = Role.Button
            contentDescription = name
            stateDescription = spoken
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, tint = Color.Unspecified, modifier = Modifier.size(28.dp))
        }
    }
}

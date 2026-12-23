package de.ctreitges.locuscraft.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackKind
import de.ctreitges.locuscraft.library.TrackSummary
import de.ctreitges.locuscraft.ui.ElevationSection
import de.ctreitges.locuscraft.ui.LibraryActions
import de.ctreitges.locuscraft.ui.components.ScreenBackHandler
import de.ctreitges.locuscraft.ui.components.TsMenuItem
import de.ctreitges.locuscraft.ui.components.TsMoreMenu
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.TsTopBar
import de.ctreitges.locuscraft.ui.theme.TsDimens

/**
 * Seite eines Tracks: Werte, „Auf der Karte zeigen“, „Track folgen“ vom Anfang oder vom Ende, „Im Planer öffnen“ und
 * das Höhenprofil; Seltenes (Bearbeiten, Kopieren, Teilen, Löschen) steht unter „Mehr“. Zurück führt zur Liste.
 * [message] steht unter dem Kopf, damit eine Absage („Erst die Navigation beenden.“) auch hier zu sehen ist.
 */
@Composable
internal fun TrackPage(
    track: TrackEntity,
    summary: TrackSummary?,
    actions: LibraryActions,
    onShare: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    message: @Composable () -> Unit = {},
) {
    ScreenBackHandler(onBack = onBack)
    Column(modifier) {
        TsTopBar(stringResource(R.string.lib_track_page), onBack, help = HelpPlace.TRACK) {
            TsMoreMenu(
                listOf(
                    TsMenuItem(stringResource(R.string.library_edit), R.drawable.ic_edit) { actions.onEditTrack(track) },
                    TsMenuItem(stringResource(R.string.library_copy), R.drawable.ic_content_copy) { actions.onCopyTrack(track) },
                    TsMenuItem(stringResource(R.string.share), R.drawable.ic_share, onClick = onShare),
                    TsMenuItem(stringResource(R.string.library_delete), R.drawable.ic_delete, destructive = true) { actions.onDeleteTrack(track) },
                ),
            )
        }
        message()
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = TsDimens.screenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row {
                LeadingIcon(activityIcon(track.activity), stringResource(activityLabel(track.activity)))
                Text(track.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
            }
            val details = trackDetails(track, summary)
            if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodyLarge)
            if (track.description.isNotEmpty()) Text(track.description, style = MaterialTheme.typography.bodyLarge)
            TsPrimaryButton(stringResource(R.string.library_show_on_map), { actions.onShowTrack(track) }, Modifier.fillMaxWidth(), R.drawable.ic_visibility)

            Text(
                stringResource(R.string.nav_follow_track),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp).semantics { heading() },
            )
            TsSecondaryButton(stringResource(R.string.lib_follow_start), { actions.onFollowTrack(track, false) }, Modifier.fillMaxWidth(), R.drawable.ic_navigation)
            TsSecondaryButton(stringResource(R.string.lib_follow_end), { actions.onFollowTrack(track, true) }, Modifier.fillMaxWidth(), R.drawable.ic_ts_backstart)

            TsSecondaryButton(
                stringResource(R.string.lib_open_planner),
                { actions.onOpenInPlanner(track) },
                Modifier.fillMaxWidth().padding(top = 12.dp),
                R.drawable.ic_route,
            )
            ElevationSection(track.id, load = { actions.loadElevation(track) }, showClimb = track.kind != TrackKind.ROUTE) { spot ->
                actions.onShowSpot(track, spot)
            }
        }
    }
}

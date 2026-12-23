package de.ctreitges.locuscraft.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.FolderGroup
import de.ctreitges.locuscraft.ui.components.TsMenuItem
import de.ctreitges.locuscraft.ui.components.TsMoreMenu
import de.ctreitges.locuscraft.ui.theme.TsDimens

internal enum class FolderPiecePosition { TOP, ONLY, MIDDLE, BOTTOM }

/** Ein Stück der Ordner-Karte: oben bzw. unten abgerundet, dazwischen gerade; Abstand vor jedem Ordner. */
@Composable
internal fun FolderPiece(position: FolderPiecePosition, content: @Composable () -> Unit) {
    val r = TsDimens.cardRadius
    val shape = when (position) {
        FolderPiecePosition.TOP -> RoundedCornerShape(topStart = r, topEnd = r)
        FolderPiecePosition.ONLY -> RoundedCornerShape(r)
        FolderPiecePosition.MIDDLE -> RoundedCornerShape(0.dp)
        FolderPiecePosition.BOTTOM -> RoundedCornerShape(bottomStart = r, bottomEnd = r)
    }
    val top = if (position == FolderPiecePosition.TOP || position == FolderPiecePosition.ONLY) TsDimens.itemSpacing else 0.dp
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = shape,
        modifier = Modifier.fillMaxWidth().padding(start = TsDimens.screenPadding, end = TsDimens.screenPadding, top = top),
    ) { Column { content() } }
}

/**
 * Kopf eines Ordners: Tippen auf Name und Anzahl klappt ihn auf oder zu. Darunter der Schalter „Auf der Karte“ und das
 * Menü [menu] (Umbenennen, Teilen, Löschen).
 */
@Composable
internal fun FolderHeader(
    group: FolderGroup,
    expanded: Boolean,
    menu: List<TsMenuItem>,
    onToggleExpanded: () -> Unit,
    onVisible: (Boolean) -> Unit,
) {
    val folder = group.folder
    val name = folder?.name ?: stringResource(R.string.library_no_folder)
    FolderPiece(if (expanded) FolderPiecePosition.TOP else FolderPiecePosition.ONLY) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onToggleExpanded).padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp)) {
            Row {
                LeadingIcon(R.drawable.ic_folder)
                Text(name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            }
            Text(stringResource(R.string.library_counts, group.tracks.size, group.points.size), style = MaterialTheme.typography.bodyLarge)
            if (folder != null && !folder.visible) {
                Text(stringResource(R.string.library_folder_hidden), style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                stringResource(if (expanded) R.string.library_close_folder else R.string.library_open_folder),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (folder != null) OnMapSwitch(folder.visible, name, onVisible, Modifier.weight(1f)) else Row(Modifier.weight(1f)) {}
            TsMoreMenu(menu, description = stringResource(R.string.lib_folder_more, name))
        }
    }
}

/** Schalter mit sichtbarer Beschriftung „Auf der Karte“; der Vorleser nennt zusätzlich den Ordner. */
@Composable
private fun OnMapSwitch(checked: Boolean, folder: String, onChange: (Boolean) -> Unit, modifier: Modifier) {
    val label = onMapLabel(folder)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.semantics { contentDescription = label })
        Text(
            stringResource(R.string.library_on_map),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.weight(1f).clearAndSetSemantics {},
        )
    }
}

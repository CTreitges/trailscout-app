package de.ctreitges.locuscraft.ui.library

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackSummary
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.ui.PhotoThumb
import de.ctreitges.locuscraft.ui.theme.TsDimens
import java.io.File

/** Track in der Liste; Tippen öffnet seine Seite, das Auge blendet ihn auf der Karte ein oder aus. */
@Composable
internal fun TrackRow(track: TrackEntity, folder: FolderEntity?, summary: TrackSummary?, modifier: Modifier, onClick: () -> Unit, onVisible: (Boolean) -> Unit) {
    ItemRow(
        icon = activityIcon(track.activity),
        iconDescription = stringResource(activityLabel(track.activity)),
        name = track.name,
        shown = Library.shownOnMap(track.visible, folder),
        modifier = modifier,
        onClick = onClick,
        onVisible = onVisible,
    ) { Text(trackDetails(track, summary), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)) }
}

/** Punkt in der Liste: erste Zeile der Notiz und Foto (F25) unter dem Namen. */
@Composable
internal fun PointRow(point: PointEntity, folder: FolderEntity?, photo: File?, modifier: Modifier, onClick: () -> Unit, onVisible: (Boolean) -> Unit) {
    val symbol = PointSymbol.of(point.symbol)
    ItemRow(
        icon = symbol.icon,
        iconDescription = stringResource(symbol.label),
        name = point.name,
        shown = Library.shownOnMap(point.visible, folder),
        modifier = modifier,
        onClick = onClick,
        onVisible = onVisible,
    ) {
        // Die ganze Notiz steht im Punkt selbst.
        Text(
            point.note.lineSequence().firstOrNull().orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (photo != null) PhotoThumb(photo, 56.dp, Modifier.padding(start = 8.dp))
    }
}

/**
 * Der Name bekommt die volle Breite und wird nie gekürzt; [details] und das Auge stehen in der Zeile darunter. So bleibt
 * er auch bei doppelter Schrift lesbar. Fehlt der Eintrag auf der Karte ([shown] = false, auch wegen seines Ordners), steht
 * „Ausgeblendet“ in einer eigenen Zeile: Neben dem Auge wäre bei großer Schrift kein Platz.
 */
@Composable
private fun ItemRow(
    @DrawableRes icon: Int,
    iconDescription: String,
    name: String,
    shown: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onVisible: (Boolean) -> Unit,
    details: @Composable RowScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)) {
        Row(Modifier.padding(end = 8.dp)) {
            LeadingIcon(icon, iconDescription)
            Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        if (!shown) Text(stringResource(R.string.vis_hidden), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth().heightIn(min = TsDimens.minTouch), verticalAlignment = Alignment.CenterVertically) {
            details()
            EyeToggle(shown, name, onVisible)
        }
    }
}

/** Auge offen = auf der Karte zu sehen. Der Vorleser nennt „Auf der Karte: <Name>“ und den Zustand. */
@Composable
private fun EyeToggle(visible: Boolean, name: String, onChange: (Boolean) -> Unit) {
    val label = onMapLabel(name)
    val hidden = stringResource(R.string.vis_hidden)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(TsDimens.buttonHeight)
            .clip(MaterialTheme.shapes.medium)
            .toggleable(value = visible, role = Role.Switch, onValueChange = onChange)
            .semantics {
                contentDescription = label
                if (!visible) stateDescription = hidden
            },
    ) {
        Icon(
            painterResource(if (visible) R.drawable.ic_visibility else R.drawable.ic_visibility_off),
            contentDescription = null,
            tint = if (visible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(28.dp),
        )
    }
}

@Composable
internal fun onMapLabel(name: String) = "${stringResource(R.string.library_on_map)}: $name"

/**
 * Symbol links vor einem Namen. [description] liest der Vorleser vor dem Namen (Gehen/Rad, Punkt-Symbol), weil der Name
 * das nicht sagt; beim Ordner ist das Symbol dekorativ (null).
 */
@Composable
internal fun LeadingIcon(@DrawableRes icon: Int, description: String? = null) {
    Icon(
        painterResource(icon),
        contentDescription = description,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(end = 12.dp).size(24.dp),
    )
}

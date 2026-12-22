package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.navigation.GuidanceSession
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.search.Place
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.ts

/** Was mit einem Treffer geht, gleich für Suche, Koordinaten und „In der Nähe“. Ein leerer Name = nur Koordinaten. */
class PlaceActions(val onShow: (Place) -> Unit, val onRoute: (Place) -> Unit, val onSave: (Place) -> Unit)

/** „3,20 km entfernt, Richtung Nordost“. */
@Composable
internal fun distanceText(distanceM: Double, bearingDeg: Double): String =
    stringResource(R.string.find_distance, LiveFormat.distance(distanceM), GuidanceSession.compassWord(bearingDeg))

/**
 * Ein Treffer: Name groß, darunter [lines]. Antippen klappt die drei Knöpfe auf (zeigen, hinführen, speichern); ohne
 * [onToggle] stehen sie immer da. [warning] steht mit eigener Farbe unter den Zeilen.
 */
@Composable
internal fun HitCard(
    title: String,
    lines: List<String>,
    place: Place,
    expanded: Boolean,
    actions: PlaceActions,
    modifier: Modifier = Modifier,
    warning: String? = null,
    onToggle: (() -> Unit)? = null,
) {
    val state = stringResource(if (expanded) R.string.find_hit_open else R.string.find_hit_closed)
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column {
            val header = if (onToggle == null) Modifier else {
                Modifier.clickable(role = Role.Button, onClick = onToggle).semantics { stateDescription = state }
            }
            Row(
                modifier = header.fillMaxWidth().heightIn(min = TsDimens.buttonHeight).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    for (line in lines) Text(line, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (warning != null) Text(warning, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.ts.warning)
                }
                if (onToggle != null) {
                    Icon(
                        painterResource(if (expanded) R.drawable.ic_keyboard_arrow_up else R.drawable.ic_keyboard_arrow_down),
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            if (expanded) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val wide = Modifier.fillMaxWidth()
                    TsPrimaryButton(stringResource(R.string.find_show), { actions.onShow(place) }, wide)
                    TsSecondaryButton(stringResource(R.string.find_route), { actions.onRoute(place) }, wide)
                    TsSecondaryButton(stringResource(R.string.find_save), { actions.onSave(place) }, wide)
                }
            }
        }
    }
}

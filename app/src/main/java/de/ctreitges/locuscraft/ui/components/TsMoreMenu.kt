package de.ctreitges.locuscraft.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.ui.theme.TsDimens

/** Eintrag im [TsMoreMenu]; [destructive] (Löschen) steht in `error` und gehört ans Ende der Liste. */
class TsMenuItem(
    val label: String,
    @param:DrawableRes val icon: Int? = null,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/** Drei-Punkte-Knopf „Mehr“ (56 dp) mit Menü für seltene Aufgaben. Die Hauptaktion eines Bildschirms gehört nicht hinein.
 * [description] nennt dem Vorleser, wozu das Menü gehört, wenn mehrere auf dem Bildschirm stehen. */
@Composable
fun TsMoreMenu(items: List<TsMenuItem>, modifier: Modifier = Modifier, description: String = stringResource(R.string.base_more)) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }, modifier = Modifier.size(TsDimens.buttonHeight)) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = description)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = MaterialTheme.colorScheme.surfaceBright) {
            items.forEach { item ->
                val color = if (item.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                DropdownMenuItem(
                    text = { Text(item.label, style = MaterialTheme.typography.bodyLarge) },
                    onClick = {
                        open = false
                        item.onClick()
                    },
                    modifier = Modifier.heightIn(min = TsDimens.buttonHeight),
                    leadingIcon = item.icon?.let { icon ->
                        { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp)) }
                    },
                    enabled = item.enabled,
                    colors = MenuDefaults.itemColors(textColor = color, leadingIconColor = color),
                )
            }
        }
    }
}

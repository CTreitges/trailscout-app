package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.LibraryQuery
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackSort
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.TsOutlinedButton

/**
 * Über der Bibliotheksliste: Suchfeld, darunter zwei große Knöpfe „Sortieren: …“ und „Filter: …“, die je einen Dialog
 * öffnen (eine Entscheidung nach der anderen statt vieler Chips auf einmal). Der Knopf nennt die aktuelle Wahl.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryFilterBar(query: LibraryQuery, onQuery: (LibraryQuery) -> Unit) {
    var sortOpen by rememberSaveable { mutableStateOf(false) }
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Context7: Compose „Text fields“ — KeyboardOptions(imeAction = Search) + KeyboardActions(onSearch) schließt die Tastatur.
        OutlinedTextField(
            value = query.text,
            onValueChange = { onQuery(query.copy(text = it)) },
            label = { Text(stringResource(R.string.library_search)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            trailingIcon = if (query.text.isEmpty()) {
                null
            } else {
                {
                    IconButton(onClick = { onQuery(query.copy(text = "")) }, modifier = Modifier.size(48.dp)) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.library_search_clear))
                    }
                }
            },
            singleLine = true,
            textStyle = TextStyle(fontSize = 20.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TsOutlinedButton(onClick = { sortOpen = true }, modifier = Modifier.heightIn(min = TsDimens.buttonHeight)) {
                IconLabel(R.drawable.ic_sort, stringResource(R.string.library_sort_button, stringResource(sortLabel(query.sort))), LocalTextStyle.current.copy(fontSize = 18.sp))
            }
            TsOutlinedButton(onClick = { filterOpen = true }, modifier = Modifier.heightIn(min = TsDimens.buttonHeight)) {
                IconLabel(R.drawable.ic_filter_list, filterLabel(query), LocalTextStyle.current.copy(fontSize = 18.sp))
            }
        }
    }

    if (sortOpen) {
        SortDialog(query.sort, onPick = { sortOpen = false; onQuery(query.copy(sort = it)) }, onDismiss = { sortOpen = false })
    }
    if (filterOpen) {
        FilterDialog(query, onQuery, onDismiss = { filterOpen = false })
    }
}

/** Hinweis über der Liste, solange etwas ausgeblendet ist, mit „Alle zeigen“; ohne Treffer eine klare Meldung. */
@Composable
fun LibraryFilterNote(query: LibraryQuery, noHits: Boolean, onQuery: (LibraryQuery) -> Unit) {
    if (!query.isFiltered) return
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(if (noHits) R.string.library_no_hits else R.string.library_filtered),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { onQuery(query.cleared()) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.library_show_all), fontSize = 18.sp)
        }
    }
}

/** Drei große Knöpfe; die aktuelle Wahl ist gefüllt (wie beim Teilen-Format). Antippen wählt und schließt. */
@Composable
private fun SortDialog(current: TrackSort, onPick: (TrackSort) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_sort), contentDescription = null) },
        title = { Text(stringResource(R.string.library_sort_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                TrackSort.entries.forEach { sort ->
                    val modifier = Modifier.fillMaxWidth().heightIn(min = TsDimens.buttonHeight)
                    val label = stringResource(sortLongLabel(sort))
                    if (sort == current) {
                        Button(onClick = { onPick(sort) }, modifier = modifier) {
                            IconLabel(R.drawable.ic_check, label, LocalTextStyle.current.copy(fontSize = 18.sp), maxLines = Int.MAX_VALUE)
                        }
                    } else {
                        TsOutlinedButton(onClick = { onPick(sort) }, modifier = modifier) { Text(label, fontSize = 18.sp) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.point_cancel), fontSize = 18.sp) } },
    )
}

/** Aktivität (Alle / Gehen / Rad) und „nur sichtbare“; wirkt sofort, „Fertig“ schließt. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterDialog(query: LibraryQuery, onQuery: (LibraryQuery) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_filter_list), contentDescription = null) },
        title = { Text(stringResource(R.string.library_filter_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.library_filter_activity), style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BigChip(stringResource(R.string.library_filter_all), query.activity == null) { onQuery(query.copy(activity = null)) }
                    BigChip(stringResource(R.string.activity_walk), query.activity == TrackActivity.WALK, R.drawable.ic_hiking) {
                        onQuery(query.copy(activity = TrackActivity.WALK))
                    }
                    BigChip(stringResource(R.string.activity_bike), query.activity == TrackActivity.BIKE, R.drawable.ic_directions_bike) {
                        onQuery(query.copy(activity = TrackActivity.BIKE))
                    }
                }
                // Ganze Zeile tippbar (große Fläche), der Schalter zeigt den Zustand.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable(role = Role.Switch) { onQuery(query.copy(onlyVisible = !query.onlyVisible)) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.library_only_visible), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = query.onlyVisible, onCheckedChange = null, modifier = Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text(stringResource(R.string.library_filter_done), fontSize = 18.sp) } },
    )
}

@Composable
private fun filterLabel(query: LibraryQuery): String {
    val parts = listOfNotNull(
        query.activity?.let { stringResource(if (it == TrackActivity.WALK) R.string.activity_walk else R.string.activity_bike) },
        if (query.onlyVisible) stringResource(R.string.library_only_visible_short) else null,
    )
    return if (parts.isEmpty()) {
        stringResource(R.string.library_filter_button_all)
    } else {
        stringResource(R.string.library_filter_button, parts.joinToString(" · "))
    }
}

private fun sortLabel(sort: TrackSort) = when (sort) {
    TrackSort.NAME -> R.string.library_sort_name
    TrackSort.DATE -> R.string.library_sort_date
    TrackSort.LENGTH -> R.string.library_sort_length
}

private fun sortLongLabel(sort: TrackSort) = when (sort) {
    TrackSort.NAME -> R.string.library_sort_name_long
    TrackSort.DATE -> R.string.library_sort_date_long
    TrackSort.LENGTH -> R.string.library_sort_length_long
}

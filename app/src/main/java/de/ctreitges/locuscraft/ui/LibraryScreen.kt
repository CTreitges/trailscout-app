package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.FolderGroup
import de.ctreitges.locuscraft.library.LibraryQuery
import de.ctreitges.locuscraft.library.TrackSummary
import de.ctreitges.locuscraft.ui.components.TsConfirmDialog
import de.ctreitges.locuscraft.ui.components.TsMenuItem
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageBar
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.TsTopBar
import de.ctreitges.locuscraft.ui.library.FolderHeader
import de.ctreitges.locuscraft.ui.library.FolderPiece
import de.ctreitges.locuscraft.ui.library.FolderPiecePosition
import de.ctreitges.locuscraft.ui.library.LibraryPage
import de.ctreitges.locuscraft.ui.library.LibraryUiState
import de.ctreitges.locuscraft.ui.library.PointRow
import de.ctreitges.locuscraft.ui.library.RenameFolderForm
import de.ctreitges.locuscraft.ui.library.ShowOnMap
import de.ctreitges.locuscraft.ui.library.TrackPage
import de.ctreitges.locuscraft.ui.library.TrackRow
import de.ctreitges.locuscraft.ui.library.Undoable
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.TsPalette

/**
 * Bibliothek: je Ordner eine Karte mit Schalter „Auf der Karte“ und Menü (Umbenennen, Teilen, Löschen), darunter Tracks
 * und Punkte mit Name in voller Breite, Werten und Auge. Ein Track öffnet seine Seite ([TrackPage]), ein Punkt den
 * Punkt-Bildschirm. Oben Suche, Sortieren und Filter ([query]); [groups] sind schon danach gefiltert und sortiert
 * (null = lädt noch). Ein Track wird ohne Rückfrage gelöscht, dafür steht in der Meldung [statusText] „Rückgängig“ für
 * den Vorgang [undo]. [ui] merkt sich zugeklappte Ordner, offenen Track und Listenstelle. Inhalt eines ausgeblendeten
 * Ordners wird blass gezeigt und trägt „Ausgeblendet“; sein Auge fragt vor dem Einblenden des Ordners ([ShowOnMap]). Unten: „Datei übernehmen“ und die Quellenangabe der Karte.
 */
@Composable
fun LibraryScreen(
    groups: List<FolderGroup>?,
    summaries: Map<Long, TrackSummary>,
    statusText: String?,
    actions: LibraryActions,
    modifier: Modifier = Modifier,
    query: LibraryQuery = LibraryQuery(),
    ui: LibraryUiState = remember { LibraryUiState() },
    undo: Undoable? = null,
) {
    var share by rememberSaveable(stateSaver = shareSaver) { mutableStateOf<ExportTarget?>(null) }
    val renamed = groups?.firstNotNullOfOrNull { group -> group.folder?.takeIf { it.id == ui.renaming } }
    val message: @Composable () -> Unit = { StatusBar(statusText, undo, actions, ui) }
    val openTrack = groups?.firstNotNullOfOrNull { group -> group.tracks.firstOrNull { it.id == ui.openTrack } }

    // Gelöscht oder weggefiltert: Die Seite soll nicht von selbst wieder aufgehen, wenn der Track zurückkommt.
    LaunchedEffect(groups, openTrack == null) { if (groups != null && openTrack == null) ui.openTrack = null }
    // Nach dem Drehen kann es weg sein: Dann geht die Formatwahl still zu.
    LaunchedEffect(groups) { if (groups != null && share?.let(groups::offers) == false) share = null }

    val page = when {
        renamed != null -> LibraryPage.RENAME_FOLDER
        openTrack != null -> LibraryPage.TRACK
        else -> LibraryPage.LIST
    }
    when (page) {
        LibraryPage.RENAME_FOLDER -> renamed?.let { folder ->
            RenameFolderForm(
                ui.renameText, { ui.renameText = it }, { actions.onRenameFolder(folder, it) }, onClose = ui::endRename, modifier.fillMaxSize(),
            )
        }
        LibraryPage.TRACK -> openTrack?.let { track ->
            TrackPage(
                track = track,
                summary = summaries[track.id],
                actions = actions,
                onShare = { share = ExportTarget.Track(track.id) },
                onBack = { ui.openTrack = null },
                modifier = modifier.fillMaxSize(),
                message = message,
            )
        }
        LibraryPage.LIST -> Column(modifier = modifier.fillMaxSize()) {
            TsTopBar(stringResource(R.string.library_title), onBack = actions.onBack, help = HelpPlace.LIBRARY)
            message()
            // Zeitmessung: erst nach dem nächsten gezeichneten Bild gilt die geänderte Liste als gezeigt.
            // Context7: Compose „Side-effects“ — LaunchedEffect mit Schlüssel, withFrameNanos wartet auf das nächste Bild.
            // Auch an query geknüpft: ändert eine Abfrage die Liste nicht, wird trotzdem gemessen (Review PR #26).
            LaunchedEffect(groups, query) {
                if (groups == null) return@LaunchedEffect
                withFrameNanos { }
                actions.onListShown(groups.sumOf { it.tracks.size })
            }
            // Erst mit geladenen Ordnern: Eine leere Liste würde die gemerkte Stelle verwerfen.
            if (groups != null) {
                FolderList(groups, summaries, actions, query, ui, { ui.startRename(it.id, it.name) }, { share = it }, Modifier.weight(1f))
            }
        }
    }
    share?.let { target ->
        ShareFormatDialog(
            onPick = { format -> share = null; actions.onShare(target, format) },
            onDismiss = { share = null },
            // Bild nur für einen Track (Ordner und Punkte haben kein Profil und keine Werte).
            onImage = (target as? ExportTarget.Track)?.let { t -> { share = null; actions.onShareImage(t.trackId) } },
        )
    }
}

/** Track oder Ordner, mehr teilt die Bibliothek nicht: Kennung, beim Ordner auch der Name. */
private val shareSaver = listSaver<ExportTarget?, Any?>(
    save = { target ->
        when (target) {
            is ExportTarget.Track -> listOf(target.trackId)
            is ExportTarget.Folder -> listOf(target.folderId, target.name)
            else -> emptyList()
        }
    },
    restore = { if (it.size == 1) ExportTarget.Track(it[0] as Long) else ExportTarget.Folder(it[0] as Long?, it[1] as String) },
)

/** Gibt es [target] noch? Ein leerer Ordner bietet kein „Teilen“ an. */
private fun List<FolderGroup>.offers(target: ExportTarget) = when (target) {
    is ExportTarget.Track -> any { group -> group.tracks.any { it.id == target.trackId } }
    is ExportTarget.Folder -> any { it.folder?.id == target.folderId && !it.isEmpty }
    else -> false
}

/** Letzte Meldung; mit [undo] steht sein Knopf („Rückgängig“, „Einblenden“) daneben und sie bleibt, bis die Frist des Vorgangs um ist. */
@Composable
private fun StatusBar(text: String?, undo: Undoable?, actions: LibraryActions, ui: LibraryUiState) {
    val resources = LocalResources.current
    val message = remember(text, undo) { text?.let { TsMessage(MessageKinds.of(resources, it), it, undo?.let { done -> resources.getString(done.action.label) }) } }
    if (message != null) {
        // Context7: Compose „Side-effects“ — DisposableEffect räumt auf, sobald die Leiste nicht mehr gezeichnet wird.
        DisposableEffect(ui) {
            ui.messageShown = true
            onDispose { ui.messageShown = false }
        }
    }
    TsMessageBar(
        message,
        onDismiss = actions.onDismissStatus,
        modifier = Modifier.padding(horizontal = TsDimens.screenPadding, vertical = 4.dp),
        onAction = { undo?.let(actions.onUndo) },
    )
}

@Composable
private fun FolderList(
    groups: List<FolderGroup>,
    summaries: Map<Long, TrackSummary>,
    actions: LibraryActions,
    query: LibraryQuery,
    ui: LibraryUiState,
    onRename: (FolderEntity) -> Unit,
    onShare: (ExportTarget) -> Unit,
    modifier: Modifier,
) {
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }

    // Jede Zeile ist ein eigenes Listenelement (nicht ein Ordner als Ganzes): ein Ordner mit 2 000 Punkten wird so nur
    // so weit gezeichnet, wie er zu sehen ist. Die Karte eines Ordners entsteht aus Kopf-, Zeilen- und Fußstück.
    // Context7: Compose „Use lazy layout keys and content types“ — eindeutige Schlüssel, contentType je Zeilenart.
    LazyColumn(state = ui.list, modifier = modifier.fillMaxWidth()) {
        // Suche, Sortieren und Filter als erste Zeilen der Liste: bei großer Schrift scrollen sie mit weg, statt
        // dauerhaft die halbe Höhe zu belegen (CI-Befund PR #26).
        item(key = "filter", contentType = "filter") { LibraryFilterBar(query, actions.onQuery) }
        item(key = "filterNote", contentType = "filterNote") {
            LibraryFilterNote(query, noHits = groups.isEmpty(), onQuery = actions.onQuery)
        }
        if (groups.isEmpty() && !query.isFiltered) {
            item {
                Text(
                    stringResource(R.string.library_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = TsDimens.screenPadding, vertical = 16.dp),
                )
            }
        }
        groups.forEach { group ->
            val folder = group.folder
            val key = folder?.id ?: LibraryUiState.NO_FOLDER
            val expanded = key !in ui.collapsed
            val faded = Modifier.alpha(if (folder == null || folder.visible) 1f else TsPalette.HIDDEN_ALPHA)
            item(key = "h$key", contentType = "header") {
                FolderHeader(
                    group = group,
                    expanded = expanded,
                    menu = folderMenu(group, onRename = onRename, onDelete = { deleting = it.id }, onShare = onShare),
                    onToggleExpanded = { ui.toggleFolder(key) },
                    onVisible = { v -> folder?.let { actions.onFolderVisible(it, v) } },
                )
            }
            if (expanded) {
                items(group.tracks, key = { "t${it.id}" }, contentType = { "track" }) { track ->
                    FolderPiece(FolderPiecePosition.MIDDLE) {
                        HorizontalDivider()
                        TrackRow(track, folder, summaries[track.id], faded, onClick = { ui.openTrack = track.id }) { actions.onTrackVisible(track, it) }
                    }
                }
                items(group.points, key = { "p${it.id}" }, contentType = { "point" }) { point ->
                    FolderPiece(FolderPiecePosition.MIDDLE) {
                        HorizontalDivider()
                        PointRow(point, folder, actions.photoFile(point.photo), faded, onClick = { actions.onEditPoint(point) }) { actions.onPointVisible(point, it) }
                    }
                }
                item(key = "f$key", contentType = "footer") { FolderPiece(FolderPiecePosition.BOTTOM) { Spacer(Modifier.height(12.dp)) } }
            }
        }
        item {
            TsSecondaryButton(
                stringResource(R.string.library_import),
                actions.onImportFile,
                Modifier.fillMaxWidth().padding(start = TsDimens.screenPadding, top = 12.dp, end = TsDimens.screenPadding),
            )
        }
        item {
            Text(
                stringResource(R.string.library_attribution),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = TsDimens.screenPadding, vertical = 16.dp),
            )
        }
    }

    groups.firstOrNull { it.folder != null && it.folder.id == deleting }?.let { group ->
        val folder = group.folder ?: return@let
        TsConfirmDialog(
            title = stringResource(R.string.lib_delete_folder_title),
            text = stringResource(R.string.library_delete_folder_question, folder.name, group.trackTotal, group.pointTotal),
            confirmLabel = stringResource(R.string.library_delete),
            onConfirm = { deleting = null; actions.onDeleteFolder(folder) },
            onDismiss = { deleting = null },
            destructive = true,
        )
    }
}

/** „Ohne Ordner“ lässt sich nur teilen, ein leerer Ordner nicht. */
@Composable
private fun folderMenu(
    group: FolderGroup,
    onRename: (FolderEntity) -> Unit,
    onDelete: (FolderEntity) -> Unit,
    onShare: (ExportTarget) -> Unit,
): List<TsMenuItem> {
    val name = group.folder?.name ?: stringResource(R.string.library_no_folder)
    return listOfNotNull(
        group.folder?.let { TsMenuItem(stringResource(R.string.lib_rename), R.drawable.ic_edit) { onRename(it) } },
        if (group.isEmpty) null
        else TsMenuItem(stringResource(R.string.share_folder), R.drawable.ic_share) { onShare(ExportTarget.Folder(group.folder?.id, name)) },
        group.folder?.let { TsMenuItem(stringResource(R.string.library_delete_folder), R.drawable.ic_delete, destructive = true) { onDelete(it) } },
    )
}

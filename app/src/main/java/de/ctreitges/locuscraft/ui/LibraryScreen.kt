package de.ctreitges.locuscraft.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import de.ctreitges.locuscraft.ui.theme.TsOutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.FolderGroup
import de.ctreitges.locuscraft.library.FolderRename
import de.ctreitges.locuscraft.library.LibraryQuery
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackKind
import de.ctreitges.locuscraft.library.TrackSummary
import de.ctreitges.locuscraft.planner.PlanFormat
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.track.ElevationProfile
import de.ctreitges.locuscraft.track.ProfilePoint
import kotlin.math.roundToInt
import java.io.File
import de.ctreitges.locuscraft.ui.library.LibraryUiState
import de.ctreitges.locuscraft.ui.library.Undoable
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.TsPalette

/** Rückmeldungen der Bibliothek an die Activity (Datenbank, Karte). */
data class LibraryActions(
    val onBack: () -> Unit,
    val onFolderVisible: (FolderEntity, Boolean) -> Unit,
    val onTrackVisible: (TrackEntity, Boolean) -> Unit,
    val onPointVisible: (PointEntity, Boolean) -> Unit,
    val onShowTrack: (TrackEntity) -> Unit,
    /** „Track folgen“ (M2b): Führung entlang des Tracks; true = vom Ende zum Anfang. */
    val onFollowTrack: (TrackEntity, Boolean) -> Unit = { _, _ -> },
    val onOpenInPlanner: (TrackEntity) -> Unit = {},
    val onEditPoint: (PointEntity) -> Unit,
    val onDeleteTrack: (TrackEntity) -> Unit,
    val onDeleteFolder: (FolderEntity) -> Unit,
    /** Ordner umbenennen; null = nicht gespeichert. */
    val onRenameFolder: suspend (FolderEntity, String) -> FolderRename? = { _, _ -> null },
    /** „Rückgängig“ für den Vorgang der stehenden Meldung. */
    val onUndo: (Undoable) -> Unit = {},
    val onShare: (ExportTarget, GeoFormat) -> Unit,
    /** Track als Bild teilen (F35): Vorschau mit Karte, Werten und Höhenprofil. */
    val onShareImage: (trackId: Long) -> Unit = {},
    val onImportFile: () -> Unit,
    /** Sortieren, Filtern, Suchen (M3a): neue Abfrage. */
    val onQuery: (LibraryQuery) -> Unit = {},
    /** Track bearbeiten bzw. kopieren (M3a). */
    val onEditTrack: (TrackEntity) -> Unit = {},
    val onCopyTrack: (TrackEntity) -> Unit = {},
    /** Liste nach einer Änderung gezeichnet (Zeitmessung Sortieren). */
    val onListShown: (trackCount: Int) -> Unit = {},
    /** Höhenprofil (M3a Teil 3): Profil laden (null = keine Höhen) bzw. angetippte Stelle auf der Karte zeigen. */
    val loadElevation: suspend (TrackEntity) -> ElevationProfile? = { null },
    val onShowSpot: (TrackEntity, ProfilePoint) -> Unit = { _, _ -> },
    /** Foto-Datei eines Punkts (F25) fürs Vorschaubild; null = ohne Foto bzw. Datei fehlt. */
    val photoFile: (String?) -> File? = { null },
)

/**
 * Bibliothek: je Ordner eine Karte mit Schalter „Auf der Karte“, darunter Tracks (Länge, Dauer, Datum) und Punkte mit
 * eigenem Schalter. Jede Track-Zeile hat einen eigenen Teilen-Knopf; der Track selbst öffnet Details mit „Auf der Karte
 * zeigen“, „Teilen“ und „Löschen“, ein Punkt den Punkt-Bildschirm; das kleinere „Ordner teilen“ gibt den ganzen Ordner
 * als Datei weiter; im Track-Dialog außerdem „Bearbeiten“ und „Kopieren“. Oben Suche, Sortieren und Filter ([query]);
 * [groups] sind schon danach gefiltert und sortiert (null = lädt noch). Ein Track wird ohne Rückfrage gelöscht, dafür
 * steht neben der Meldung „Rückgängig“ für den Vorgang [undo]. [ui] merkt sich zugeklappte Ordner, offenen Track und Listenstelle. Inhalt eines ausgeblendeten Ordners wird blass gezeigt. Unten: „Datei übernehmen“ und die Quellenangabe der Karte.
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
    var deleteFolder by remember { mutableStateOf<FolderGroup?>(null) }
    var share by remember { mutableStateOf<ExportTarget?>(null) }
    val noFolderName = stringResource(R.string.library_no_folder)

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.library_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            Button(onClick = actions.onBack, modifier = Modifier.heightIn(min = TsDimens.buttonHeight)) {
                Text(stringResource(R.string.library_back), fontSize = 20.sp)
            }
        }
        statusText?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = TsDimens.screenPadding))
            if (undo != null) {
                TextButton(
                    onClick = { actions.onUndo(undo) },
                    modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = TsDimens.minTouch),
                ) { Text(stringResource(R.string.quick_point_undo), fontSize = 18.sp) }
            }
        }
        // Zeitmessung: erst nach dem nächsten gezeichneten Bild gilt die geänderte Liste als gezeigt.
        // Context7: Compose „Side-effects“ — LaunchedEffect mit Schlüssel, withFrameNanos wartet auf das nächste Bild.
        // Auch an query geknüpft: ändert eine Abfrage die Liste nicht, wird trotzdem gemessen (Review PR #26).
        LaunchedEffect(groups, query) {
            if (groups == null) return@LaunchedEffect
            withFrameNanos { }
            actions.onListShown(groups.sumOf { it.tracks.size })
        }
        // Erst mit geladenen Ordnern: Eine leere Liste würde die gemerkte Stelle verwerfen.
        if (groups == null) return@Column
        // Jede Zeile ist ein eigenes Listenelement (nicht ein Ordner als Ganzes): ein Ordner mit 2 000 Punkten wird so nur
        // so weit gezeichnet, wie er zu sehen ist. Die Karte eines Ordners entsteht aus Kopf-, Zeilen- und Fußstück.
        // Context7: Compose „Use lazy layout keys and content types“ — eindeutige Schlüssel, contentType je Zeilenart.
        LazyColumn(state = ui.list, modifier = Modifier.weight(1f).fillMaxWidth()) {
            // Suche, Sortieren und Filter als erste Zeilen der Liste: bei großer Schrift scrollen sie mit weg, statt
            // dauerhaft die halbe Höhe zu belegen (CI-Befund PR #26, Ordner-Fuß bei doppelter Schrift nicht mehr im Bild).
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
                val key = group.folder?.id ?: LibraryUiState.NO_FOLDER
                val expanded = key !in ui.collapsed
                val faded = Modifier.alpha(if (group.folder == null || group.folder.visible) 1f else TsPalette.HIDDEN_ALPHA)
                item(key = "h$key", contentType = "header") {
                    FolderHeader(
                        group = group,
                        expanded = expanded,
                        onToggleExpanded = { ui.toggleFolder(key) },
                        onVisible = { v -> group.folder?.let { actions.onFolderVisible(it, v) } },
                    )
                }
                if (expanded) {
                    items(group.tracks, key = { "t${it.id}" }, contentType = { "track" }) { track ->
                        FolderPiece(FolderPiecePosition.MIDDLE) {
                            HorizontalDivider()
                            TrackRow(
                                track = track,
                                summary = summaries[track.id],
                                modifier = faded,
                                onClick = { ui.openTrack = track.id },
                                onShare = { share = ExportTarget.Track(track.id) },
                            ) { actions.onTrackVisible(track, it) }
                        }
                    }
                    items(group.points, key = { "p${it.id}" }, contentType = { "point" }) { point ->
                        FolderPiece(FolderPiecePosition.MIDDLE) {
                            HorizontalDivider()
                            PointRow(point, actions.photoFile(point.photo), faded, onClick = { actions.onEditPoint(point) }) { actions.onPointVisible(point, it) }
                        }
                    }
                    item(key = "f$key", contentType = "footer") {
                        FolderFooter(
                            group = group,
                            onDeleteFolder = { deleteFolder = group },
                            onShareFolder = { share = ExportTarget.Folder(group.folder?.id, group.folder?.name ?: noFolderName) },
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
            item {
                TsOutlinedButton(
                    onClick = actions.onImportFile,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding).heightIn(min = TsDimens.buttonHeight),
                ) { Text(stringResource(R.string.library_import), fontSize = 18.sp) }
            }
            item {
                Text(
                    stringResource(R.string.library_attribution),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = TsDimens.screenPadding, vertical = 16.dp),
                )
            }
        }
    }

    val closeTrack = { ui.openTrack = null }
    val openTrack = groups?.firstNotNullOfOrNull { group -> group.tracks.firstOrNull { it.id == ui.openTrack } }
    openTrack?.let { track ->
        TrackDialog(
            track = track,
            summary = summaries[track.id],
            onShow = { closeTrack(); actions.onShowTrack(track) },
            onFollow = { closeTrack(); actions.onFollowTrack(track, false) },
            onDelete = { closeTrack(); actions.onDeleteTrack(track) },
            onShare = { closeTrack(); share = ExportTarget.Track(track.id) },
            onEdit = { closeTrack(); actions.onEditTrack(track) },
            onCopy = { closeTrack(); actions.onCopyTrack(track) },
            onDismiss = closeTrack,
            elevation = {
                ElevationSection(track.id, load = { actions.loadElevation(track) }, showClimb = track.kind != TrackKind.ROUTE) { spot ->
                    closeTrack()
                    actions.onShowSpot(track, spot)
                }
            },
        )
    }
    share?.let { target ->
        ShareFormatDialog(
            onPick = { format -> share = null; actions.onShare(target, format) },
            onDismiss = { share = null },
            // Bild nur für einen Track (Ordner und Punkte haben kein Profil und keine Werte).
            onImage = (target as? ExportTarget.Track)?.let { t -> { share = null; actions.onShareImage(t.trackId) } },
        )
    }
    deleteFolder?.let { group ->
        val folder = group.folder ?: return@let
        ConfirmDeleteDialog(
            question = stringResource(R.string.library_delete_folder_question, folder.name, group.tracks.size, group.points.size),
            onConfirm = { deleteFolder = null; actions.onDeleteFolder(folder) },
            onDismiss = { deleteFolder = null },
        )
    }
}

private enum class FolderPiecePosition { TOP, ONLY, MIDDLE, BOTTOM }

/** Ein Stück der Ordner-Karte: oben bzw. unten abgerundet, dazwischen gerade; Abstand vor jedem Ordner. */
@Composable
private fun FolderPiece(position: FolderPiecePosition, content: @Composable () -> Unit) {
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

@Composable
private fun FolderHeader(group: FolderGroup, expanded: Boolean, onToggleExpanded: () -> Unit, onVisible: (Boolean) -> Unit) {
    val folder = group.folder
    val name = folder?.name ?: stringResource(R.string.library_no_folder)
    FolderPiece(if (expanded) FolderPiecePosition.TOP else FolderPiecePosition.ONLY) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onToggleExpanded).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LeadingIcon(R.drawable.ic_folder)
            Column(modifier = Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.library_counts, group.tracks.size, group.points.size),
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (folder != null && !folder.visible) {
                    Text(stringResource(R.string.library_folder_hidden), style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    stringResource(if (expanded) R.string.library_close_folder else R.string.library_open_folder),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (folder != null) VisibilitySwitch(folder.visible, name, onVisible)
        }
    }
}

/**
 * Verteilt wie SpaceBetween (erster Knopf links, letzter rechts), meldet aber 48 dp Mindestabstand: FlowRow bricht
 * danach um, wenn zwei Knöpfe mit diesem Abstand nicht mehr nebeneinander passen. Ein Knopf allein in seiner Zeile steht
 * rechts (leerer Ordner: „Ordner löschen“ bleibt an seinem Platz; umgebrochen stehen beide rechts untereinander).
 */
// Context7: Compose „Flow layouts“ — horizontalArrangement steuert die Verteilung, spacing den Abstand beim Umbrechen.
private val SpreadApart = object : Arrangement.Horizontal {
    override val spacing = 48.dp

    override fun Density.arrange(totalSize: Int, sizes: IntArray, layoutDirection: LayoutDirection, outPositions: IntArray) {
        val arrangement = if (sizes.size == 1) Arrangement.End else Arrangement.SpaceBetween
        with(arrangement) { arrange(totalSize, sizes, layoutDirection, outPositions) }
    }
}

/** Senkrechter Abstand, wenn „Ordner löschen“ umbricht: mit den Innenabständen 48 dp zwischen den Trefferflächen. */
private val FolderFooterLineGap = 32.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FolderFooter(group: FolderGroup, onDeleteFolder: () -> Unit, onShareFolder: () -> Unit) {
    FolderPiece(FolderPiecePosition.BOTTOM) {
        HorizontalDivider()
        // „Ordner teilen“ ist zweitrangig: kleiner und zurückhaltend, mindestens 48 dp von „Ordner löschen“ entfernt.
        // Passt beides nicht nebeneinander (große Schrift, langes Wort), rutscht „Ordner löschen“ in eine eigene Zeile,
        // statt abgeschnitten zu werden („Ordner lös…“, App-Prüfung F1).
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = SpreadApart,
            verticalArrangement = Arrangement.spacedBy(FolderFooterLineGap),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (!group.isEmpty) {
                TextButton(
                    onClick = onShareFolder,
                    modifier = Modifier.padding(8.dp).heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                ) {
                    Icon(painterResource(R.drawable.ic_share), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.share_folder), fontSize = 15.sp)
                }
            }
            if (group.folder != null) {
                TextButton(
                    onClick = onDeleteFolder,
                    modifier = Modifier.padding(8.dp).heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { IconLabel(R.drawable.ic_delete, stringResource(R.string.library_delete_folder), LocalTextStyle.current.copy(fontSize = 18.sp)) }
            }
        }
    }
}

@Composable
private fun TrackRow(
    track: TrackEntity,
    summary: TrackSummary?,
    modifier: Modifier,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onVisible: (Boolean) -> Unit,
) {
    ItemRow(
        icon = activityIcon(track.activity),
        iconDescription = stringResource(activityLabel(track.activity)),
        title = track.name,
        subtitle = trackDetails(track, summary),
        visible = track.visible,
        modifier = modifier,
        onClick = onClick,
        onVisible = onVisible,
    ) { RowShareButton(stringResource(R.string.share_track, track.name), onShare) }
}

/** Teilen-Knopf in der Zeile: eigenes Symbol mit Beschriftung „Teilen“; der Vorleser nennt „Track teilen: <Name>“. */
@Composable
private fun RowShareButton(description: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .padding(start = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .sizeIn(minWidth = 56.dp, minHeight = 56.dp)
            .padding(4.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_share),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Text(
            stringResource(R.string.share),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun PointRow(point: PointEntity, photo: File?, modifier: Modifier, onClick: () -> Unit, onVisible: (Boolean) -> Unit) {
    ItemRow(
        icon = PointSymbol.of(point.symbol).icon,
        iconDescription = stringResource(PointSymbol.of(point.symbol).label),
        title = point.name,
        subtitle = point.note.lineSequence().firstOrNull().orEmpty(),
        visible = point.visible,
        modifier = modifier,
        onClick = onClick,
        onVisible = onVisible,
        // Foto (F25) als kleines Vorschaubild vor dem Schalter.
        extra = { if (photo != null) PhotoThumb(photo, 56.dp, Modifier.padding(start = 8.dp)) },
    )
}

@Composable
private fun ItemRow(
    @DrawableRes icon: Int,
    iconDescription: String,
    title: String,
    subtitle: String,
    visible: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onVisible: (Boolean) -> Unit,
    extra: @Composable () -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LeadingIcon(icon, iconDescription)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        extra()
        VisibilitySwitch(visible, title, onVisible)
    }
}

/** Schalter mit sichtbarer Beschriftung „Auf der Karte“; der Vorleser nennt zusätzlich das Objekt. */
@Composable
private fun VisibilitySwitch(checked: Boolean, what: String, onChange: (Boolean) -> Unit) {
    val label = stringResource(R.string.library_on_map)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(start = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.semantics { contentDescription = "$label: $what" },
        )
    }
}

@Composable
private fun TrackDialog(
    track: TrackEntity,
    summary: TrackSummary?,
    onShow: () -> Unit,
    onFollow: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
    elevation: @Composable () -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(activityIcon(track.activity)), contentDescription = stringResource(activityLabel(track.activity))) },
        title = { Text(track.name) },
        text = {
            // Mit Höhenprofil wird der Dialog hoch: scrollbar, damit bei großer Schrift alle Knöpfe erreichbar bleiben.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val details = trackDetails(track, summary)
                if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodyLarge)
                if (track.description.isNotEmpty()) Text(track.description, style = MaterialTheme.typography.bodyLarge)
                elevation()
                TsOutlinedButton(onClick = onFollow, modifier = Modifier.fillMaxWidth().heightIn(min = TsDimens.buttonHeight)) {
                    IconLabel(R.drawable.ic_navigation, stringResource(R.string.nav_follow_track), LocalTextStyle.current.copy(fontSize = 18.sp))
                }
                TextButton(onClick = onEdit) { IconLabel(R.drawable.ic_edit, stringResource(R.string.library_edit), LocalTextStyle.current.copy(fontSize = 18.sp)) }
                TextButton(onClick = onCopy) { IconLabel(R.drawable.ic_content_copy, stringResource(R.string.library_copy), LocalTextStyle.current.copy(fontSize = 18.sp)) }
                TextButton(onClick = onShare) { IconLabel(R.drawable.ic_share, stringResource(R.string.share), LocalTextStyle.current.copy(fontSize = 18.sp)) }
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { IconLabel(R.drawable.ic_delete, stringResource(R.string.library_delete), LocalTextStyle.current.copy(fontSize = 18.sp)) }
            }
        },
        confirmButton = { Button(onClick = onShow) { Text(stringResource(R.string.library_show_on_map), fontSize = 18.sp) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_close), fontSize = 18.sp) } },
    )
}

/**
 * Format wählen: drei große Knöpfe (bei einem Track als vierter „Bild“, F35), GPX zuerst und als einziger gefüllt (versteht fast jede App, auch Locus); KML/KMZ
 * zurückhaltend umrandet. Text mittig, auch wenn er zweizeilig umbricht (App-Prüfung F9).
 */
@Composable
fun ShareFormatDialog(onPick: (GeoFormat) -> Unit, onDismiss: () -> Unit, onImage: (() -> Unit)? = null) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.share_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FORMATS.forEach { (format, label) ->
                    val modifier = Modifier.fillMaxWidth().heightIn(min = TsDimens.buttonHeight)
                    val text: @Composable RowScope.() -> Unit = {
                        Text(stringResource(label), fontSize = 18.sp, textAlign = TextAlign.Center)
                    }
                    if (format == GeoFormat.GPX) {
                        Button(onClick = { onPick(format) }, modifier = modifier, content = text)
                    } else {
                        TsOutlinedButton(onClick = { onPick(format) }, modifier = modifier, content = text)
                    }
                }
                if (onImage != null) {
                    TsOutlinedButton(onClick = onImage, modifier = Modifier.fillMaxWidth().heightIn(min = TsDimens.buttonHeight)) {
                        Text(stringResource(R.string.share_image), fontSize = 18.sp, textAlign = TextAlign.Center)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.point_cancel), fontSize = 18.sp) } },
    )
}

private val FORMATS = listOf(
    GeoFormat.GPX to R.string.share_gpx,
    GeoFormat.KML to R.string.share_kml,
    GeoFormat.KMZ to R.string.share_kmz,
)

/**
 * „566 m · 0:07:12 · 01.12.2026 22:50“; Länge/Dauer erst, wenn berechnet. Geplante Routen beginnen mit „Geplante
 * Route“ und nennen geschätzte Dauer und Anstieg: „Geplante Route · 12,3 km · ca. 3 h 10 min · 420 m bergauf · …“.
 * Das Datum fehlt, wenn der Name es schon trägt („Aufzeichnung 01.12.2026 14:02“, App-Prüfung F3).
 */
@Composable
private fun trackDetails(track: TrackEntity, summary: TrackSummary?): String {
    val values = when {
        summary == null -> null
        // Gleiche Wörter und Rundung wie im Planer (planner_summary, PlanState.Ready.totalM), Review PR #15.
        track.kind == TrackKind.ROUTE -> stringResource(
            R.string.planner_summary,
            PlanFormat.distance(summary.lengthM.roundToInt()),
            PlanFormat.duration((summary.durationMillis / 1000).toInt()),
            track.plannedAscentM ?: 0,
        )
        else -> "${LiveFormat.distance(summary.lengthM)} · ${LiveFormat.duration(summary.durationMillis)}"
    }
    val label = if (track.kind == TrackKind.ROUTE) stringResource(R.string.library_route) else null
    val start = track.startedAtMillis
    return detailLine(label, values, track.name, LiveFormat.dateTime(start), LiveFormat.isoDateTime(start))
}

/**
 * Teile mit „ · “ verbinden; [date] nur, wenn [name] dieses Datum nicht schon trägt — in [date] selbst oder einer
 * anderen Schreibweise aus [sameDate] („2026-11-30 23:19“ bei eingelesenen Tracks).
 */
internal fun detailLine(label: String?, values: String?, name: String, date: String, vararg sameDate: String): String {
    val named = (listOf(date) + sameDate).any { name.contains(it) }
    return listOfNotNull(label, values, date.takeUnless { named }).joinToString(" · ")
}

private fun activityIcon(activity: TrackActivity) = when (activity) {
    TrackActivity.WALK -> R.drawable.ic_hiking
    TrackActivity.BIKE -> R.drawable.ic_directions_bike
}

private fun activityLabel(activity: TrackActivity) = when (activity) {
    TrackActivity.WALK -> R.string.activity_walk
    TrackActivity.BIKE -> R.string.activity_bike
}

/**
 * Symbol links in Ordner- und Listenzeilen. [description] liest der Vorleser vor dem Namen (Gehen/Rad, Punkt-Symbol),
 * weil der Name das nicht sagt; beim Ordner ist das Symbol dekorativ (null).
 */
@Composable
private fun LeadingIcon(@DrawableRes icon: Int, description: String? = null) {
    Icon(
        painterResource(icon),
        contentDescription = description,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(end = 12.dp).size(24.dp),
    )
}

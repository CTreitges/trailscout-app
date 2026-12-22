package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.recording.SaveForm

/**
 * Track bearbeiten (F29), auch „Name ändern“ nach einer Aufzeichnung: Name, Beschreibung, Aktivität, Ordner. Unter dem Titel steht der bisherige Name.
 */
@Composable
fun TrackEditScreen(
    track: TrackEntity,
    folders: List<FolderEntity>,
    onSave: (SaveForm) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SaveTrackScreen(
        title = stringResource(R.string.track_edit_title),
        initial = editForm(track, folders),
        summary = track.name,
        folders = folders.map { it.name },
        onSave = onSave,
        onCancel = onCancel,
        modifier = modifier,
    )
}

/** Vorbelegung: jetzige Angaben; Ordnerfeld leer, wenn der Track ohne Ordner ist (oder die Liste noch lädt). */
internal fun editForm(track: TrackEntity, folders: List<FolderEntity>) =
    SaveForm(track.name, track.description, track.activity, folders.firstOrNull { it.id == track.folderId }?.name.orEmpty())

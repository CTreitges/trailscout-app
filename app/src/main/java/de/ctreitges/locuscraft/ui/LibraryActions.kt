package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.FolderRename
import de.ctreitges.locuscraft.library.LibraryQuery
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.track.ElevationProfile
import de.ctreitges.locuscraft.track.ProfilePoint
import de.ctreitges.locuscraft.ui.library.Undoable
import java.io.File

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
    /** „Schließen“ an der stehenden Meldung. */
    val onDismissStatus: () -> Unit = {},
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

package de.ctreitges.locuscraft.library

/** Gelöschter Track mit allen Trackpunkten, damit „Rückgängig“ ihn unverändert wieder einfügen kann. */
class DeletedTrack(val track: TrackEntity, val points: List<TrackPointEntity>)

/** Ergebnis von [LibraryDao.renameFolder]. */
enum class FolderRename { DONE, TAKEN, EMPTY, GONE }

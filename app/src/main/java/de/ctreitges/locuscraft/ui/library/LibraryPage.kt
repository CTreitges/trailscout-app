package de.ctreitges.locuscraft.ui.library

/**
 * Was innerhalb der Bibliothek den Bildschirm füllt. Ob die Meldung dort zu sehen ist, steht nicht hier, sondern in
 * [LibraryUiState.messageShown]: Eine Seite ohne Meldung hält damit von selbst die Frist für „Rückgängig“ an.
 */
internal enum class LibraryPage { LIST, TRACK, RENAME_FOLDER }

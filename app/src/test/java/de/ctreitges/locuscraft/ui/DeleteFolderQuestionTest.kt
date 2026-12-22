package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.LibraryQuery
import de.ctreitges.locuscraft.library.LibraryView
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.ui.library.UndoDelete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * „Ordner löschen“ lässt sich nicht zurücknehmen: Die Rückfrage nennt genau so viele Tracks und Punkte, wie danach in
 * der Datenbank fehlen, auch wenn Filter oder Suche nur einen Teil zeigen. Prüfung TF-LIBRARY2, Runde 1, Probe c1.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class DeleteFolderQuestionTest {
    @get:Rule
    val rule = createComposeRule()

    private val lib = MemoryLibraryDao()
    private val library = LibraryController(
        ApplicationProvider.getApplicationContext<Context>(), CoroutineScope(Dispatchers.Unconfined), lib, undoDelete = UndoDelete(),
    ) {}

    private fun track(name: String, folder: Long, activity: TrackActivity = TrackActivity.WALK, visible: Boolean = false, state: TrackState = TrackState.SAVED) =
        runBlocking { lib.insertTrack(TrackEntity(name = name, startedAtMillis = 1_000, folderId = folder, activity = activity, visible = visible, state = state)) }

    private fun stock() = lib.data.value.let { it.tracks.size to it.points.size }

    private fun questionMatchesTheDatabase(query: LibraryQuery, shownTracks: Int) {
        val eifel = runBlocking { lib.insertFolder(FolderEntity(name = "Eifel")) }
        val mosel = runBlocking { lib.insertFolder(FolderEntity(name = "Mosel")) }
        track("Radtour", eifel, TrackActivity.BIKE, visible = true)
        repeat(10) { track("Tour $it", eifel) }
        track("Läuft gerade", eifel, state = TrackState.RECORDING) // bleibt beim Löschen stehen, zählt also nicht
        track("Radtour an der Mosel", mosel, TrackActivity.BIKE, visible = true)
        for ((folder, count) in listOf(eifel to 50, mosel to 3)) {
            runBlocking { lib.insertPoints(List(count) { PointEntity(name = "Punkt $it", lat = 50.0, lon = 7.0, symbol = "VIEW", folderId = folder, visible = false, createdAtMillis = 1) }) }
        }
        library.updateQuery(query)
        var listed = 0
        rule.setContent {
            val tracks by remember { lib.observeSavedTracks() }.collectAsState(initial = emptyList())
            val data by lib.data.collectAsState()
            val groups = LibraryView.apply(Library.groups(data.folders, tracks, data.points), emptyMap(), library.query)
            groups.firstOrNull { it.folder?.id == eifel }?.let { listed = it.tracks.size }
            LibraryScreen(groups, emptyMap(), null, library.actions({}, {}), query = library.query, ui = library.ui)
        }
        rule.waitForIdle()
        assertEquals("die Liste zeigt nur die Treffer", shownTracks, listed)

        val menu = "Mehr zum Ordner Eifel"
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription(menu))
        rule.onNodeWithContentDescription(menu).performClick()
        rule.onNodeWithText("Ordner löschen").performClick()
        val question = rule.onNode(hasText("mit allem darin", substring = true)).fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString()
        val (tracks, points) = Regex("Tracks: (\\d+), Punkte: (\\d+)").find(question)!!.destructured
        val before = stock()
        rule.onNodeWithText("Löschen").performClick()
        rule.waitForIdle()
        val after = stock()

        assertEquals("genannt = gelöscht", tracks.toInt() to points.toInt(), before.first - after.first to before.second - after.second)
        assertEquals("nur dieser Ordner", 2 to 3, after)
    }

    @Test
    fun withoutFilter() = questionMatchesTheDatabase(LibraryQuery(), shownTracks = 11)

    @Test
    fun withActivityFilter() = questionMatchesTheDatabase(LibraryQuery(activity = TrackActivity.BIKE), shownTracks = 1)

    @Test
    fun withOnlyVisible() = questionMatchesTheDatabase(LibraryQuery(onlyVisible = true), shownTracks = 1)

    @Test
    fun withSearch() = questionMatchesTheDatabase(LibraryQuery(text = "radtour"), shownTracks = 1)
}

package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.ui.library.UndoDelete
import de.ctreitges.locuscraft.ui.library.Undoable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Ein Punkt wird ohne Rückfrage gelöscht und kommt mit „Rückgängig“ unverändert zurück. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class PointDeleteUiTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun oneTapDeletesAndUndoBringsItBack() {
        val lib = MemoryLibraryDao()
        var done: Undoable? = null
        val library = LibraryController(
            ApplicationProvider.getApplicationContext<Context>(), CoroutineScope(Dispatchers.Unconfined), lib,
            undoDelete = UndoDelete(), onUndoable = { done = it },
        ) {}
        val point = runBlocking {
            lib.point(lib.insertPoint(PointEntity(name = "Blick", lat = 50.0, lon = 7.0, symbol = "flag", note = "Bank", createdAtMillis = 0)))!!
        }
        library.openPoint(point.id)
        rule.show(1f) {
            library.pointEdit?.let { edit ->
                PointEditScreen(
                    PointRules.form(edit.point, ""), isNew = false, coordinates = "50,0 7,0", folders = emptyList(),
                    onSave = {}, onCancel = {}, onDelete = { library.deletePoint(edit) },
                )
            }
        }
        rule.onNodeWithText("Punkt löschen").performScrollTo().performClick()

        assertNull(runBlocking { lib.point(point.id) })
        assertNull(library.pointEdit)
        assertEquals("Punkt gelöscht: Blick", done!!.message)
        library.undo(done!!)
        assertEquals(point, runBlocking { lib.point(point.id) })
    }
}

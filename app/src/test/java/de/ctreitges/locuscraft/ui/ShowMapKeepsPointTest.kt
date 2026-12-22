package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.TrackEntity
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Review-Befund 5: „Zur Karte“ nach einem Import (onNewIntent) verwarf einen neuen, noch nicht gespeicherten Punkt.
 * Erwartet: Kartenbildschirm, das Punkt-Formular bleibt offen und behält seine Werte.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ShowMapKeepsPointTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = AppDatabase.build(context, "show-map-test.db")

    @After
    fun close() {
        db.close()
        context.deleteDatabase("show-map-test.db")
    }

    @Test
    fun showMapKeepsUnsavedNewPoint() {
        val controller = LibraryController(context, TestScope(), db.libraryDao()) {}
        controller.screen = Screen.LIBRARY
        controller.startNewPoint(50.342, 6.951)
        val before = controller.pointEdit

        controller.showMap()

        assertEquals(Screen.MAP, controller.screen)
        assertTrue(controller.pointEdit?.isNew == true)
        assertEquals(before, controller.pointEdit)
    }

    /**
     * Review PR #26: „Zur Karte“ von außen ließ ein offenes Track-Bearbeiten stehen; „Bibliothek“ öffnete später wieder
     * das alte Formular statt der Liste. Der Track steht schon gespeichert in der Datenbank, es geht nichts verloren.
     */
    @Test
    fun showMapClosesTrackEdit() {
        val controller = LibraryController(context, TestScope(), db.libraryDao()) {}
        controller.screen = Screen.LIBRARY
        controller.trackEdit = TrackEntity(id = 1, name = "Runde", startedAtMillis = 0)

        controller.showMap()

        assertEquals(Screen.MAP, controller.screen)
        assertNull(controller.trackEdit)
    }
}

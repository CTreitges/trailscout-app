package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.LibraryQuery
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackSort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Review-Befund: Ein Punkt im Punkt-Bildschirm und die offene Bibliothek gingen beim Neuaufbau der Activity
 * (Drehen, Dunkelmodus, Prozessende) verloren. Zustand über onSaveInstanceState → neuer Controller → gleicher Stand.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class LibraryControllerStateTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = AppDatabase.build(context, "controller-state-test.db")

    @After
    fun close() {
        db.close()
        context.deleteDatabase("controller-state-test.db")
    }

    private fun controller() = LibraryController(context, TestScope(), db.libraryDao()) {}

    @Test
    fun newPointAndScreenSurviveRecreation() {
        val before = controller()
        before.screen = Screen.LIBRARY
        before.startNewPoint(50.342, 6.951)
        val out = Bundle()
        before.saveState(out)

        val after = controller()
        after.restoreState(out)

        assertEquals(Screen.LIBRARY, after.screen)
        assertEquals(before.pointEdit, after.pointEdit)
        assertEquals(true, after.pointEdit?.isNew)
    }

    @Test
    fun existingPointWithAndWithoutFolderRoundTrips() {
        val p = PointEntity(id = 7, name = "Quelle", lat = 50.1, lon = 6.9, symbol = "WATER", note = "kalt", folderId = 3, visible = false, createdAtMillis = 99)
        for (point in listOf(p, p.copy(folderId = null))) {
            val edit = PointEdit(point, isNew = false)
            assertEquals(edit, PointEdit.fromBundle(edit.toBundle()))
        }
    }

    /** M3a Teil 2: Sortieren, Filter, Suchtext und der offene Bearbeiten-Bildschirm überstehen das Drehen. */
    @Test
    fun queryAndTrackEditSurviveRecreation() = runBlocking {
        val id = db.libraryDao().insertTrack(TrackEntity(name = "Runde", startedAtMillis = 1))
        val before = controller()
        before.screen = Screen.LIBRARY
        val q = LibraryQuery(sort = TrackSort.LENGTH, activity = TrackActivity.BIKE, onlyVisible = true, text = "eifel")
        before.updateQuery(q)
        before.trackEdit = db.libraryDao().track(id)
        val out = Bundle()
        before.saveState(out)

        val after = LibraryController(context, CoroutineScope(Dispatchers.Default), db.libraryDao()) {}
        after.restoreState(out)
        withTimeout(5_000) { while (after.trackEdit == null) delay(10) }

        assertEquals(q, after.query)
        assertEquals(before.trackEdit, after.trackEdit)
    }

    @Test
    fun nothingSavedMeansMapWithoutEditor() {
        val c = controller()
        c.restoreState(Bundle())
        assertEquals(Screen.MAP, c.screen)
        assertNull(c.pointEdit)
        assertNull(c.trackEdit)
        assertEquals(LibraryQuery(), c.query)
        c.restoreState(null)
        assertNull(c.pointEdit)
    }
}

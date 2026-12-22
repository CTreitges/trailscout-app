package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.PointPhotos
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.points.PhotoRules
import de.ctreitges.locuscraft.points.PointRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * S1 mit echtem [LibraryController], echter Datenbank und echten Dateien: Zurück im Punkt-Formular löscht ein neues Foto
 * erst nach „Verwerfen“; der gespeicherte Punkt und sein Foto bleiben in jedem Fall.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class FormsGuardPhotoTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = AppDatabase.build(context, "forms-guard-test.db")
    private val lib = db.libraryDao()
    private val controller = LibraryController(context, CoroutineScope(Dispatchers.Default), lib) {}

    @After
    fun close() {
        db.close()
        context.deleteDatabase("forms-guard-test.db")
    }

    private fun file(name: String) = File(context.filesDir, "${PointPhotos.DIR}/$name")
    private fun photoFile() = PhotoRules.newName().also { name -> file(name).apply { parentFile!!.mkdirs() }.writeText("jpeg") }

    @Test
    fun backKeepsTheNewPhotoUntilDiscard() {
        val old = photoFile()
        val fresh = photoFile()
        val before = runBlocking {
            val id = lib.insertPoint(PointEntity(name = "Blick", lat = 50.3, lon = 6.9, symbol = "VIEW", createdAtMillis = 1, photo = old))
            lib.point(id)!!
        }
        controller.pointEdit = PointEdit(before, isNew = false).let { it.copy(point = it.point.copy(photo = fresh)) }
        rule.setContent {
            controller.pointEdit?.let { edit ->
                PointEditScreen(
                    initial = PointRules.form(edit.point, ""), isNew = false, coordinates = "", folders = emptyList(),
                    onSave = {}, onCancel = controller::cancelPointEdit, onDelete = null,
                    photoChanged = controller.photo.busy || edit.point.photo != edit.savedPhoto,
                )
            }
        }

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("Änderungen speichern?").assertIsDisplayed()
        assertTrue("neues Foto noch da", file(fresh).exists())
        assertEquals(fresh, controller.pointEdit?.point?.photo)

        rule.onNodeWithText("Verwerfen").performClick()
        rule.waitUntil(5_000) { !file(fresh).exists() }
        assertNull(controller.pointEdit)
        assertTrue("gespeichertes Foto bleibt", file(old).exists())
        assertEquals("gespeicherter Punkt unverändert", before, runBlocking { lib.point(before.id) })
    }
}

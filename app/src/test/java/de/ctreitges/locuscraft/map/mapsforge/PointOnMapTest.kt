package de.ctreitges.locuscraft.map.mapsforge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.ui.LibraryController
import de.ctreitges.locuscraft.ui.library.Undoable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Der ganze Weg eines Punkts auf der OpenAndroMaps-Karte: langes Tippen, Speichern, Datenbank im Speicher, Ebene,
 * Zeichenbefehl an der getippten Stelle. Echte Bildpunkte prüft PointPixelsTest, die echte Datenbank LibraryDaoTest.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.LEGACY) // zeichnet nicht, merkt sich aber jeden Zeichenbefehl
class PointOnMapTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val lib = MemoryLibraryDao()
    private var button: Undoable? = null
    private val library = LibraryController(context, CoroutineScope(Dispatchers.Unconfined), lib, onUndoable = { button = it }) {}

    /** Linke obere Ecke jedes Symbols im letzten Bild und die Stelle, an der [spot] darin liegt. */
    private class Seen(val icons: List<Pair<Float, Float>>, val spot: Pair<Float, Float>)

    @Volatile private var spot = MapsforgeStage.CENTER
    @Volatile private var seen = Seen(emptyList(), 0f to 0f)
    private val stage = MapsforgeStage { canvas, at ->
        val icons = ICON.findAll(shadowOf(canvas).description).map { it.groupValues[1].toFloat() to it.groupValues[2].toFloat() }.toList()
        seen = Seen(icons, at(spot).let { it.x to it.y })
    }.also { it.follow(lib, library.selected.id) }

    @After fun close() = stage.close()

    private fun saveAt(x: Float, y: Float, folder: String? = null) {
        spot = stage.longPress(x, y)
        library.startNewPoint(spot.lat, spot.lon)
        val edit = library.pointEdit!!
        library.savePoint(edit, PointRules.form(edit.point, folder ?: library.folderNameFor(edit, lib.data.value.folders, lib.data.value.points)))
    }

    private fun assertDrawnAtTheSpot() {
        assertTrue("Symbol erscheint", stage.drawUntil { seen.icons.size == 1 })
        val (left, top) = seen.icons.single()
        assertEquals("waagrecht", seen.spot.first, left + MapsforgeStage.ICON_PX / 2f, 1.5f)
        assertEquals("senkrecht", seen.spot.second, top + MapsforgeStage.ICON_PX / 2f, 1.5f)
    }

    @Test
    fun aLongPressedAndSavedPointIsDrawnWhereTheFingerWas() {
        stage.drawOn()
        assertEquals("vorher kein Symbol", 0, seen.icons.size)
        saveAt(640f, 800f)
        assertDrawnAtTheSpot()
    }

    @Test
    fun theUsualFolderIsHiddenAndThePointIsDrawnAnyway() {
        runBlocking { lib.insertFolder(FolderEntity(name = "Meine Punkte", visible = false)) }
        saveAt(640f, 800f)
        assertDrawnAtTheSpot()
    }

    @Test
    fun showingTheHiddenFolderDrawsThePoint() {
        runBlocking { lib.insertFolder(FolderEntity(name = "Mosel", visible = false)) }
        saveAt(640f, 800f, folder = "Mosel")
        library.tapMap(null) // daneben getippt: Der Punkt ist nicht mehr gewählt
        stage.drawOn()
        assertEquals("Ordner ausgeblendet", 0, seen.icons.size)
        library.undo(checkNotNull(button) { "kein Knopf an der Meldung" })
        assertDrawnAtTheSpot()
    }

    private companion object {
        val ICON = Regex("""Bitmap \(120 x 120\) at \((-?[\d.]+),(-?[\d.]+)\)""")
    }
}

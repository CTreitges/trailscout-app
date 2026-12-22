package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.points.PointSymbol
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** [RoomParkingPoints] auf der echten Datenbank mit Vorbestand: Es kommt nur der neue Punkt dazu. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ParkingDbTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = AppDatabase.build(context, "parking-test.db")
    private val lib = db.libraryDao()
    private val store = RoomParkingPoints(lib)

    @After
    fun close() {
        db.close()
        context.deleteDatabase("parking-test.db")
    }

    @Test
    fun newSpotLeavesPointsAndFoldersAlone() = runBlocking {
        val folderId = lib.folderFor("Eifel")
        lib.insertPoint(PointRules.newPoint(50.3, 6.9, "Hütte", 1).copy(folderId = folderId, note = "Schlüssel links", photo = "a.jpg"))
        val points = lib.allPoints()
        val folders = lib.allFolders()

        val spot = PointRules.newPoint(50.4, 7.0, "Parkplatz", 2).copy(symbol = PointSymbol.PARKING.name)
        val (first, folder) = store.add(spot, "Parkplatz")
        assertEquals("Parkplatz", folder?.name)
        assertEquals(first, store.point(first.id).first())
        val (second, _) = store.add(spot, "Parkplatz")
        assertEquals("derselbe Ordner", first.folderId, second.folderId)

        assertEquals(points, lib.allPoints().filter { it.id != first.id && it.id != second.id })
        assertEquals(folders, lib.allFolders().filter { it.id != first.folderId })
        lib.deletePoint(first.id)
        assertNull(store.point(first.id).first())
    }
}

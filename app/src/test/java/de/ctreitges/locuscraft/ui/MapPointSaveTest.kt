package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** „Liegt richtig“ bis in die echte Datenbank: gespeichert ist genau die Kartenmitte, nach „Abbrechen“ nichts. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MapPointSaveTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = AppDatabase.build(context, "map-point-test.db")
    private val lib = db.libraryDao()
    private val library = LibraryController(context, CoroutineScope(Dispatchers.Unconfined), lib) {}
    private val map = FakePlacingMap(GeoPoint(50.123456789, 7.987654321))
    private val mapPoint = MapPointController(map, clock = map::now, onPlace = { library.startNewPoint(it.lat, it.lon) }).apply { open() }

    @After
    fun close() {
        db.close()
        context.deleteDatabase("map-point-test.db")
    }

    @Test
    fun savesExactlyTheMapCentre() = runBlocking {
        mapPoint.place()
        library.cancelPointEdit()
        assertTrue("abgebrochen: nichts gespeichert", lib.observePoints().first().isEmpty())

        mapPoint.place()
        val edit = library.pointEdit!!
        library.savePoint(edit, PointRules.form(edit.point, ""))
        val saved = withTimeout(5_000) { lib.observePoints().first { it.isNotEmpty() } }.single()
        assertEquals(GeoPoint(50.123456789, 7.987654321), GeoPoint(saved.lat, saved.lon))
    }
}

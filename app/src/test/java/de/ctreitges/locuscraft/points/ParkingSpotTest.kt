package de.ctreitges.locuscraft.points

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.library.HiddenPoint
import de.ctreitges.locuscraft.ui.ParkingController
import de.ctreitges.locuscraft.ui.ParkingPoints
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper

/** Bibliothek im Speicher; [gate] hält das Speichern an, [fails] lässt es scheitern. */
internal class FakeParkingPoints(vararg existing: PointEntity) : ParkingPoints {
    val stored = MutableStateFlow(existing.toList())
    val folder = FolderEntity(id = 7, name = "Parkplatz")
    var folderVisible = true
    var gate: CompletableDeferred<Unit>? = null
    var fails = false

    override fun point(id: Long): Flow<PointEntity?> = stored.map { points -> points.firstOrNull { it.id == id } }

    override suspend fun add(point: PointEntity, folderName: String): Pair<PointEntity, FolderEntity?> {
        gate?.await()
        if (fails) throw IOException("Speicher voll")
        assertEquals("Parkplatz", folderName)
        val added = point.copy(id = (stored.value.maxOfOrNull { it.id } ?: 0) + 1, folderId = folder.id)
        stored.value += added
        return added to folder.copy(visible = folderVisible)
    }
}

/** Parkplatz merken und vergessen: Nur die Nummer wird gemerkt, an der Bibliothek ändert sich sonst nichts. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ParkingSpotTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val here = GeoPoint(50.36, 6.95)
    private val home = PointEntity(id = 3, name = "Zuhause", lat = 50.1, lon = 6.8, symbol = "HOUSE", folderId = 1, createdAtMillis = 5)
    private val library = FakeParkingPoints(home)
    private val hidden = mutableListOf<HiddenPoint>()
    private val scopes = mutableListOf<CoroutineScope>()

    /** Wie nach einem Neustart der App: alles neu, nur die Einstellungen und die Bibliothek bleiben. */
    private fun start(): ParkingController {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job()).also { scopes += it }
        return ParkingController(context.resources, scope, ParkingSpot(context), library, onHidden = { hidden += it }, now = { 1_764_610_330_000L }).also {
            it.start()
            idle()
        }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @After
    fun stop() = scopes.forEach { it.cancel() }

    @Test
    fun parkingSpotSurvivesARestart() {
        assertNull(start().car)
        scopes.last().let { start().park(here) }
        idle()
        stop()
        val again = start()
        assertTrue(again.ready)
        assertEquals(here, again.car?.let { GeoPoint(it.lat, it.lon) })
        assertEquals("PARKING", again.car?.symbol)
        assertTrue(again.car?.name.orEmpty(), again.car?.name.orEmpty().startsWith("Parkplatz 01.12.2025"))
    }

    @Test
    fun collectedKeepsThePointAndEverythingElse() {
        val parking = start()
        parking.park(here)
        idle()
        val before = library.stored.value
        assertEquals(2, before.size)
        parking.collected()
        idle()
        assertNull(parking.car)
        assertEquals("kein Punkt gelöscht oder geändert", before, library.stored.value)
        assertEquals(home, library.stored.value.first())
        stop()
        assertNull("auch nach dem Neustart vergessen", start().car)
    }

    @Test
    fun afterCollectedANewSpotCanBeSet() {
        val parking = start()
        parking.park(here)
        idle()
        parking.collected()
        idle()
        val there = GeoPoint(50.4, 7.0)
        parking.park(there)
        idle()
        assertEquals(there.lat, parking.car!!.lat, 0.0)
        assertEquals(3, library.stored.value.size)
    }

    /** Gelöscht heißt: Die Seite bietet wieder „Hier parke ich“ an, auch nach einem Neustart. */
    @Test
    fun deletedPointIsForgotten() {
        val parking = start()
        parking.park(here)
        idle()
        library.stored.value = listOf(home)
        idle()
        assertNull(parking.car)
        assertTrue(parking.ready)
        stop()
        assertNull("auch nach dem Neustart", start().car)
        assertEquals("kein anderer Punkt geändert", listOf(home), library.stored.value)
    }

    @Test
    fun pointDeletedWhileTheAppWasClosedIsForgotten() {
        ParkingSpot(context).remember(99)
        val parking = start()
        assertTrue(parking.ready)
        assertNull(parking.car)
        parking.park(here)
        idle()
        assertEquals("neu parken geht", here.lat, parking.car!!.lat, 0.0)
    }

    /** Löschen und „Rückgängig“ in der Bibliothek: Der Punkt kommt mit derselben Nummer zurück (`putBackPoint`). */
    @Test
    fun undoOfDeleteBringsTheCarBack() {
        val parking = start()
        parking.park(here)
        idle()
        val before = library.stored.value
        val car = parking.car
        library.stored.value = listOf(home)
        idle()
        assertNull(parking.car)
        library.stored.value = before
        idle()
        assertNotNull("wieder der Parkplatz", parking.car)
        assertEquals(car, parking.car)
        assertEquals("kein anderer Punkt geändert", before, library.stored.value)
    }

    /** Dazwischen neu geparkt oder schon abgeholt: Der zurückgeholte Punkt ist dann nur noch ein Punkt. */
    @Test
    fun undoOfDeleteDoesNotReplaceANewerDecision() {
        val parking = start()
        parking.park(here)
        idle()
        val old = library.stored.value.last()
        library.stored.value = listOf(home, home.copy(id = 50))
        idle()
        parking.park(GeoPoint(50.4, 7.0))
        idle()
        library.stored.value += old
        idle()
        assertEquals("neu geparkt", 50.4, parking.car!!.lat, 0.0)
        parking.collected()
        idle()
        val all = library.stored.value
        library.stored.value = listOf(home)
        idle()
        library.stored.value = all
        idle()
        assertNull("abgeholt", parking.car)
    }

    @Test
    fun renamedAndMovedPointStaysTheParkingSpot() {
        val parking = start()
        parking.park(here)
        idle()
        library.stored.value = library.stored.value.map { if (it.symbol == "PARKING") it.copy(name = "Am Friedhof", lat = 50.37) else it }
        idle()
        assertEquals("Am Friedhof", parking.car?.name)
        assertEquals(50.37, parking.car!!.lat, 0.0)
    }

    @Test
    fun doubleTapCreatesOnePoint() {
        val gate = CompletableDeferred<Unit>().also { library.gate = it }
        val parking = start()
        parking.park(here)
        parking.park(here)
        assertTrue(parking.saving)
        gate.complete(Unit)
        parking.park(here)
        idle()
        parking.park(here)
        idle()
        assertFalse(parking.saving)
        assertEquals(1, library.stored.value.count { it.symbol == "PARKING" })
    }

    /** Activity neu aufgebaut, während die alte noch speichert: Die neue erfährt den Parkplatz trotzdem. */
    @Test
    fun savingSurvivesTheEndOfTheOldActivity() {
        val gate = CompletableDeferred<Unit>().also { library.gate = it }
        start().park(here)
        stop()
        val next = start()
        assertNull(next.car)
        gate.complete(Unit)
        idle()
        assertEquals(here.lat, next.car!!.lat, 0.0)
        assertEquals(1, library.stored.value.count { it.symbol == "PARKING" })
    }

    @Test
    fun failedSavingSaysSoAndCanBeRepeated() {
        library.fails = true
        val parking = start()
        parking.park(here)
        idle()
        assertNull(parking.car)
        assertEquals("Der Parkplatz ließ sich nicht speichern. Versuche es noch einmal.", parking.notice)
        library.fails = false
        parking.park(here)
        idle()
        assertEquals(here.lat, parking.car!!.lat, 0.0)
    }

    @Test
    fun hiddenFolderIsNamed() {
        library.folderVisible = false
        val parking = start()
        parking.park(here)
        idle()
        val about = hidden.single()
        assertTrue(about.message, about.message.contains("„Parkplatz“ ist ausgeblendet"))
        assertEquals(library.folder.id to parking.car!!.id, about.folderId to about.pointId)
        assertNull("nicht zweimal", parking.notice)
    }

    @Test
    fun onlyAFreshExactPositionCounts() {
        fun block(access: LocationAccess = LocationAccess.PRECISE, on: Boolean = true, fix: FixState = FixState.FRESH, accuracyM: Float? = 8f) =
            ParkingRules.block(access, on, fix, accuracyM)
        assertNull(block())
        assertEquals(ParkingBlock.NOT_ALLOWED, block(access = LocationAccess.NONE, on = false))
        assertEquals(ParkingBlock.APPROXIMATE, block(access = LocationAccess.APPROXIMATE))
        assertEquals(ParkingBlock.LOCATION_OFF, block(on = false, fix = FixState.STALE))
        assertEquals("Tiefgarage", ParkingBlock.NO_FIX, block(fix = FixState.STALE))
        assertEquals(ParkingBlock.NO_FIX, block(fix = FixState.NONE))
        assertNull(block(accuracyM = 50f))
        assertNull("unbekannt sperrt nicht, die Seite sagt es", block(accuracyM = null))
        assertEquals("grobe Netz-Position", ParkingBlock.TOO_INEXACT, block(accuracyM = 1_500f))
        assertEquals(ParkingBlock.LOCATION_OFF, block(on = false, accuracyM = 1_500f))
    }

    /** Je Zeile: Genauigkeit des Standorts, größter Abstand mit „Du stehst am Auto.“ und der nächste, bei dem wieder die Richtung dasteht. */
    @Test
    fun atTheCarFollowsTheAccuracyOfThePosition() {
        for ((accuracy, last, next) in listOf(Triple(3f, 5.0, 5.1), Triple(null, 5.0, 5.1), Triple(12f, 12.0, 12.1), Triple(20f, 20.0, 20.1), Triple(50f, 20.0, 20.1))) {
            assertTrue("$accuracy m genau, $last m weg", ParkingRules.atCar(last, accuracy))
            assertFalse("$accuracy m genau, $next m weg", ParkingRules.atCar(next, accuracy))
        }
        assertTrue(ParkingRules.atCar(0.0, 50f))
        assertFalse("zu ungenau, um da zu sein", ParkingRules.atCar(0.0, 50.1f))
    }
}

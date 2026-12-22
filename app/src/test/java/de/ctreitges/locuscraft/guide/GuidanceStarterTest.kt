package de.ctreitges.locuscraft.guide

import android.Manifest
import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.location.MapLocation
import de.ctreitges.locuscraft.map.MapEngine
import de.ctreitges.locuscraft.map.MapKind
import de.ctreitges.locuscraft.navigation.GuidanceTarget
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/** „Track folgen“ und „Zurück zum Start“ bis zum Start des Dienstes; ohne Routing-Daten, also ohne Ansagen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class GuidanceStarterTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val lib = MemoryLibraryDao()
    private var message: String? = null
    private var started = 0

    private inline fun <reified T> fake(crossinline answer: (String) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            answer(method.name) ?: if (method.returnType == Boolean::class.javaPrimitiveType) false else null
        } as T

    private val starter: GuidanceStarter by lazy {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()
        val mapLocation = fake<MapLocation> { null }
        val engine = fake<MapEngine> {
            when (it) {
                "getView" -> View(app)
                "getLocation" -> mapLocation
                "getKind" -> MapKind.PMTILES
                else -> null
            }
        }
        lateinit var self: GuidanceStarter
        GuidanceStarter(
            activity, LocationController(activity, engine, null) { null }, lib::trackPoints,
            onMessage = { message = it },
            askPermissions = { self.onPermission() },
            onStarted = { started++ },
        ).also { self = it }
    }

    @After
    fun reset() {
        NavigationHub.pending = null
    }

    private fun recording(points: Int, state: TrackState = TrackState.RECORDING): TrackEntity = runBlocking {
        val id = lib.insertTrack(TrackEntity(name = "Runde", startedAtMillis = 1, state = state))
        lib.insertTrackPoints(List(points) { TrackPointEntity(trackId = id, lat = 50.0 + it * 0.001, lon = 7.0, timeMillis = it * 1_000L, altitudeM = null) })
        lib.track(id)!!
    }

    private fun waitUntilPrepared() {
        val end = System.nanoTime() + 20_000_000_000
        while (starter.preparing != null && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertNull("Vorbereitung endet", starter.preparing)
    }

    @Test
    fun backToStartLeadsFromHereToTheBeginning() {
        val track = recording(points = 20)

        starter.followTrack(track, reversed = true)
        assertEquals("„Führung wird vorbereitet“ steht da", track, starter.preparing)
        waitUntilPrepared()

        val target = NavigationHub.pending as GuidanceTarget.FollowTrack
        assertEquals("Runde (zurück)", target.name)
        assertEquals(GeoPoint(50.019, 7.0), target.points.first())
        assertEquals("Ziel ist der Anfang", GeoPoint(50.0, 7.0), target.points.last())
        assertEquals(1, started)
        assertTrue("Grund steht da: $message", message!!.startsWith("Ohne Abbiege-Ansagen: "))
        assertEquals("die Aufzeichnung bleibt unverändert", 20, lib.data.value.trackPoints.size)
    }

    @Test
    fun followingStartsAtTheBeginning() {
        starter.followTrack(recording(points = 20, state = TrackState.SAVED))
        waitUntilPrepared()

        val target = NavigationHub.pending as GuidanceTarget.FollowTrack
        assertEquals("Runde", target.name)
        assertEquals(GeoPoint(50.0, 7.0), target.points.first())
        assertNotNull(message)
    }

    @Test
    fun tooShortSaysSoAndCancelStartsNothing() {
        starter.followTrack(recording(points = 1), reversed = true)
        waitUntilPrepared()
        assertEquals("Der Track hat zu wenige Punkte zum Folgen.", message)

        message = null
        starter.followTrack(recording(points = 20), reversed = true)
        starter.cancelPreparing()
        waitUntilPrepared()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertNull(NavigationHub.pending)
        assertNull(message)
        assertEquals(0, started)
    }
}

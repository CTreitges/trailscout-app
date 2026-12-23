package de.ctreitges.locuscraft.guide

import android.Manifest
import android.app.Application
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.navigation.GuidanceRules
import de.ctreitges.locuscraft.navigation.GuidanceTarget
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.TileFixture
import de.ctreitges.locuscraft.routing.files.RoutingFiles
import de.ctreitges.locuscraft.settings.AppSettings
import de.ctreitges.locuscraft.settings.SettingsStore
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.brokenRouteNotes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowToneGenerator
import java.io.File
import java.time.Duration

/**
 * Review PR #23: ein zweiter Start ohne neues Ziel (Doppeltippen) beendete die gerade gestartete Navigation, und der
 * Ende-Zeitgeber einer erreichten Route stoppte eine danach gestartete neue Führung.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NavigationServiceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val start = GeoPoint(50.3434, 6.9524)

    /** 10 m nach Norden: der erste Fix am Start liegt schon im Zielbereich. */
    private val shortRoute = Route(
        profile = RoutingProfile.HIKING,
        waypoints = listOf(start, GeoPoint(50.34349, 6.9524)),
        points = listOf(RoutePoint(50.3434, 6.9524, null, 0.0), RoutePoint(50.34349, 6.9524, null, 8.0)),
        lengthM = 10, durationS = 8, ascentM = 0, hints = emptyList(),
    )
    private val track = GuidanceTarget.FollowTrack(
        "Runde",
        listOf(start, GeoPoint(50.3450, 6.9524), GeoPoint(50.3470, 6.9524)),
        GuidanceRules.FOOT,
    )

    @Before
    fun allow() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    @After
    fun clear() {
        app.getSystemService(AudioManager::class.java).mode = AudioManager.MODE_NORMAL
        ShadowToneGenerator.reset()
        SettingsStore.save(app, AppSettings())
        NavigationHub.pending = null
        NavigationHub.publish(null)
    }

    private fun startIntent() = Intent(app, NavigationService::class.java).setAction(NavigationService.ACTION_START)

    private fun begin(target: GuidanceTarget): ServiceController<NavigationService> {
        NavigationHub.pending = target
        return Robolectric.buildService(NavigationService::class.java, startIntent()).create().startCommand(0, 1)
    }

    private fun fix(p: GeoPoint) {
        val location = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = p.lat
            longitude = p.lon
            accuracy = 5f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        shadowOf(app.getSystemService(LocationManager::class.java)).simulateLocation(location)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun secondStartWithoutNewTargetKeepsTheRunningGuidance() {
        val service = begin(track)
        assertNotNull(NavigationHub.state.value)
        service.withIntent(startIntent()).startCommand(0, 2) // Doppeltippen: Ziel schon abgeholt
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull("zweiter Start ohne Ziel beendet nichts", NavigationHub.state.value)
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
    }

    @Test
    fun newGuidanceAfterArrivalIsNotStoppedByTheOldTimer() {
        val service = begin(GuidanceTarget.FollowRoute(shortRoute))
        fix(start)
        assertTrue("Ziel erreicht", NavigationHub.state.value?.view?.finished == true)
        NavigationHub.pending = track
        service.withIntent(startIntent()).startCommand(0, 2)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(15))
        val state = NavigationHub.state.value
        assertNotNull("Track folgen läuft weiter", state)
        assertTrue(state!!.view.isTrack)
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
    }

    @Test
    fun arrivalEndsTheServiceButKeepsTheMessage() {
        val service = begin(GuidanceTarget.FollowRoute(shortRoute))
        fix(start)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(15))
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        assertTrue("„Ziel erreicht“ bleibt bis zum Schließen", NavigationHub.state.value?.view?.finished == true)
    }

    /** Track verlassen: 300 m daneben, so oft gemessen, dass die Führung es meldet. */
    private fun leaveTheTrack() {
        begin(track)
        fix(start)
        repeat(5) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            fix(GeoPoint(50.3434 + it * 1e-5, 6.9566))
        }
        assertTrue("Hinweis steht da", NavigationHub.state.value!!.view.off)
    }

    @Test
    fun leavingTheTrackBeepsWithoutACall() {
        leaveTheTrack()
        assertEquals(1, ShadowToneGenerator.getPlayedTones().size)
    }

    /** Im Anruf schweigt auch der Warnton; der Hinweis auf dem Bildschirm bleibt. */
    @Test
    fun leavingTheTrackDuringACallOnlyShowsTheWarning() {
        app.getSystemService(AudioManager::class.java).mode = AudioManager.MODE_IN_CALL
        leaveTheTrack()
        assertEquals(0, ShadowToneGenerator.getPlayedTones().size)
    }

    /** Von der Route abgekommen, aber die Offline-Routen dort sind kaputt: Gerechnet wird mit der echten Engine. */
    @Test
    fun aBrokenAreaOnRecalculationIsNoted() { // von E5_N45 nach E5_N50, beide kaputt
        recalculate(south = 49.99, TileFixture.garbage, TileFixture.garbage)
        assertEquals("nur das genannte Gebiet", setOf("E5_N45"), brokenRouteNotes(app).broken())
    }

    /** Die Route bleibt nördlich der Grenze und die Engine nennt kein Gebiet: Vermerkt wird trotzdem nur der kaputte Nachbar. */
    @Test
    fun aBrokenNeighbourOnRecalculationIsNoted() {
        recalculate(south = 50.004, TileFixture.unnamed.getValue("zu kurz"), TileFixture.healthy())
        assertEquals(setOf("E5_N45"), brokenRouteNotes(app).broken())
    }

    /** Die Führung endet, während die App noch 2 GB nach dem Schaden durchsucht: Die Prüfung läuft nicht im Haupt-Thread und hört auf. */
    @Test
    fun theCheckEndsWithTheGuidance() {
        val service = leaveTheRoute(south = 50.004) {
            File(it, "E5_N45.rd5").writeBytes(TileFixture.unnamed.getValue(TileFixture.INSIDE))
            TileFixture.saveHuge(File(it, "E5_N50.rd5"))
        }
        fun checking() = Thread.getAllStackTraces().filterValues { stack -> stack.any { "TileCheck" in it.className } }.keys
        waitUntil { checking().isNotEmpty() }
        assertEquals("liest im Hintergrund, Log: ${navLog()}", listOf(false), checking().map { it == Looper.getMainLooper().thread })
        val ended = System.nanoTime()
        service.destroy()
        waitUntil { checking().isEmpty() }
        val ms = (System.nanoTime() - ended) / 1_000_000
        assertTrue("liest noch $ms ms weiter", ms < 1_000)
        assertEquals("Vermerk", emptySet<String>(), brokenRouteNotes(app).broken())
    }

    /** Führt ab [south] 2 km nach Norden, kommt gleich vom Weg ab und wartet auf die Neuberechnung. */
    private fun recalculate(south: Double, e5n45: ByteArray, e5n50: ByteArray) {
        leaveTheRoute(south) { for ((name, bytes) in listOf("E5_N45" to e5n45, "E5_N50" to e5n50)) File(it, "$name.rd5").writeBytes(bytes) }
        waitUntil { navLog().any { "keine Routing-Daten" in it } }
        assertTrue("Log: ${navLog()}", navLog().any { "keine Routing-Daten" in it })
    }

    private fun leaveTheRoute(south: Double, saveTiles: (File) -> Unit): ServiceController<NavigationService> {
        ShadowLog.clear()
        File("src/main/assets/brouter/profiles2").copyRecursively(RoutingFiles.profileDir(app), overwrite = true)
        saveTiles(RoutingFiles.segmentDir(app))
        val line = (0..20).map { GeoPoint(south + it * 0.001, 6.95) }
        val route = shortRoute.copy(
            waypoints = listOf(line.first(), line.last()),
            points = line.mapIndexed { i, p -> RoutePoint(p.lat, p.lon, null, i * 80.0) }, lengthM = 2_224, durationS = 1_600,
        )
        val service = begin(GuidanceTarget.FollowRoute(route))
        fix(line.first())
        repeat(5) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            fix(GeoPoint(south + it * 1e-5, 6.9542))
        }
        return service
    }

    private fun waitUntil(done: () -> Boolean) {
        val deadline = System.nanoTime() + 30_000_000_000
        while (!done() && System.nanoTime() < deadline) {
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun navLog(): List<String> = ShadowLog.getLogsForTag("LcNav").map { it.msg }

    /** M3b Teil 3: Sprachausgabe an (Vorgabe) → die Start-Ansage geht an die Stimme. */
    @Test
    fun withVoiceOnTheStartIsAnnounced() {
        ShadowLog.clear()
        begin(track)
        fix(start)
        assertTrue(navLog().toString(), navLog().any { it.startsWith("Ansage START") })
        assertFalse(navLog().toString(), navLog().any { it.startsWith("Stumm") })
    }

    /** Sprachausgabe aus → nichts an die Stimme (auch kein Warnton), die Ansage steht nur im Log. */
    @Test
    fun withVoiceOffTheNavigationStaysSilent() {
        SettingsStore.save(app, AppSettings(voice = false))
        ShadowLog.clear()
        begin(track)
        fix(start)
        assertTrue(navLog().toString(), navLog().any { it.startsWith("Stumm (Sprachausgabe aus) START") })
        assertFalse(navLog().toString(), navLog().any { it.startsWith("Ansage ") })
        assertTrue("Führung läuft trotzdem", NavigationHub.state.value != null)
    }
}

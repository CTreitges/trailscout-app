package de.ctreitges.locuscraft.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.location.MapLocation
import de.ctreitges.locuscraft.location.PointHere
import de.ctreitges.locuscraft.map.MapEngine
import de.ctreitges.locuscraft.recording.RecordingProfile
import de.ctreitges.locuscraft.recording.RecordingRules
import de.ctreitges.locuscraft.recording.RecordingStatus
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.weather.ApproxPlace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.time.Duration

/**
 * Ohne Karte (Prüfer TF-SHELL): Der Kartenmotor liefert dann keine Position. „Punkt hier“, „Standort teilen“, „GPS &
 * Kompass“, „Mein Standort als Start“ und „Aufzeichnen“ arbeiten mit der Position des Handys; „Route planen“ ist mit
 * Grund gesperrt ([ToolboxTest]).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WithoutMapTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val here = GeoPoint(50.3356, 6.9475)

    /** Wie vor dem Laden der ersten Karte: `isAttached` ist false, jede Position null. */
    private inline fun <reified T> fake(crossinline answer: (String) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            answer(method.name) ?: if (method.returnType == Boolean::class.javaPrimitiveType) false else null
        } as T

    private val mapLocation = fake<MapLocation> { null }
    private val engine = fake<MapEngine> { if (it == "getView") View(app) else if (it == "getLocation") mapLocation else null }
    private lateinit var location: LocationController

    @Before
    fun visibleAppWithoutMap() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(manager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        location = LocationController(Robolectric.buildActivity(ComponentActivity::class.java).create().get(), engine, null) { null }
        location.setStarted(true)
    }

    private fun gpsArrives(accuracyM: Float = 6f, ageMs: Long = 0) {
        shadowOf(manager).simulateLocation(
            Location(LocationManager.GPS_PROVIDER).apply {
                latitude = here.lat
                longitude = here.lon
                accuracy = accuracyM
                time = System.currentTimeMillis() - ageMs
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - ageMs * 1_000_000
            },
        )
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Die nächste Messung; ohne Zeitsprung verwirft das Test-GPS sie (höchstens eine je Sekunde). */
    private fun gpsChangesTo(accuracyM: Float) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        gpsArrives(accuracyM)
        assertEquals("Position ist angekommen", accuracyM, location.lastFix()?.accuracyM)
    }

    /** Stand der Position nach der nächsten Prüfung, wie der Kartenbildschirm ihn liest. */
    private fun fixNow(): FixState {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        scope.launch { location.watchFix() }
        scope.cancel()
        return location.fix
    }

    @Test
    fun pointHereIsSavedAtThePhonesPosition() {
        assertEquals("noch kein Standort", PointHere.NO_FIX, LocationState.pointHere(location.access, fixNow(), locationOn = true))
        gpsArrives()
        assertEquals(PointHere.SAVE, LocationState.pointHere(location.access, fixNow(), locationOn = true))
        assertEquals(here, location.lastPosition())
    }

    private val saved = mutableListOf<GeoPoint>()
    private val messages = MapMessages(app.resources)

    private fun tapPointHere(saidM: Float? = null) {
        fixNow()
        pointHere(location, messages, askPermission = {}, saidM) { lat, lon -> saved += GeoPoint(lat, lon) }
    }

    /** „Trotzdem speichern“ in der Meldung, die gerade dasteht. */
    private fun tapSaveAnyway() {
        rule.waitForIdle()
        val notice = shown!!
        assertEquals(NoticeAction.SAVE_ANYWAY, notice.action)
        notice.ready = true
        messages.act(notice, NoticeConditions(), NoticeEffects(savePointAnyway = ::tapPointHere))
    }

    private var shown: ShownNotice? = null

    private fun assertMessage(text: String?) {
        rule.waitForIdle()
        assertEquals(text, shown?.message?.text)
    }

    @Test
    fun aPositionOf50MetresIsSavedAtOnce() {
        rule.setContent { shown = messages.shown(NoticeConditions()) }
        gpsArrives(accuracyM = 50f)
        tapPointHere()
        assertEquals(listOf(here), saved)
        assertMessage(null)
    }

    @Test
    fun aCoarserPositionIsSavedOnlyWhenTheUserSaysSo() {
        rule.setContent { shown = messages.shown(NoticeConditions()) }
        gpsArrives(accuracyM = 51f)
        tapPointHere()
        assertEquals("nicht still gespeichert", emptyList<GeoPoint>(), saved)
        assertMessage(app.getString(R.string.fix4_point_inexact, "± 51 m"))
        tapSaveAnyway()
        assertEquals(listOf(here), saved)
    }

    /** GPS weg, das Netz übernimmt: Zugestimmt war 80 m, nicht 1500 m. */
    @Test
    fun saveAnywayAsksAgainWhenThePositionGotMuchCoarser() {
        rule.setContent { shown = messages.shown(NoticeConditions()) }
        gpsArrives(accuracyM = 80f)
        tapPointHere()
        assertMessage(app.getString(R.string.fix4_point_inexact, "± 80 m"))
        gpsChangesTo(1500f)
        tapSaveAnyway()
        assertEquals("nicht still gespeichert", emptyList<GeoPoint>(), saved)
        assertMessage(app.getString(R.string.fix4_point_inexact, "± 1500 m"))
        tapSaveAnyway()
        assertEquals("zweites Tippen", listOf(here), saved)
        assertMessage(null)
    }

    @Test
    fun saveAnywayIgnoresSmallChanges() {
        rule.setContent { shown = messages.shown(NoticeConditions()) }
        gpsArrives(accuracyM = 80f)
        tapPointHere()
        gpsChangesTo(90f)
        tapSaveAnyway()
        assertEquals(listOf(here), saved)
        assertMessage(null)
    }

    /** Zwischen Meldung und „Trotzdem speichern“ kam nichts Neues mehr: Die Stelle ist alt, gespeichert wird nichts. */
    @Test
    fun saveAnywayRefusesAnOldPosition() {
        rule.setContent { shown = messages.shown(NoticeConditions()) }
        gpsArrives(accuracyM = 80f, ageMs = 31_000)
        tapPointHere(saidM = 80f)
        assertEquals(emptyList<GeoPoint>(), saved)
        assertMessage(app.getString(R.string.quick_point_no_fix))
    }

    @Test
    fun sharingShowsAndSendsThePosition() {
        gpsArrives()
        var sent: LocationFix? = null
        rule.show(1f) { LocationShareScreen(location::lastFix, hasPermission = true, onShare = { sent = it }, onAllowLocation = {}, onClose = {}) }
        rule.onNodeWithText("50,33560", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Teilen …").performClick()
        assertEquals(here, sent?.point)
        assertEquals(6f, sent?.accuracyM)
    }

    /** Quelle von „GPS & Kompass“ und der Großen Anzeige, mit allem, was diese auswerten. */
    @Test
    fun compassSourceHasAFreshPosition() {
        assertNull("noch kein Standort", location.lastLocation())
        gpsArrives()
        val last = location.lastLocation()!!
        assertEquals(here, GeoPoint(last.latitude, last.longitude))
        assertEquals(6f, last.accuracy)
        assertEquals(FixState.FRESH, LocationState.fix(last.elapsedRealtimeNanos, SystemClock.elapsedRealtimeNanos()))
    }

    @Test
    fun weatherKnowsThePlaceAndItsAge() {
        gpsArrives()
        val spot = WeatherSpot.of(
            location = location.lastPosition()?.let { ApproxPlace.of(it.lat, it.lon) },
            ageMs = location.lastFixNanos()?.let { (SystemClock.elapsedRealtimeNanos() - it) / 1_000_000 },
            approximate = false,
            mapCenter = null,
        )
        assertEquals(WeatherSpot(ApproxPlace.of(here.lat, here.lon)!!, SpotSource.LOCATION), spot)
    }

    @Test
    fun compassShowsPositionAndAccuracy() {
        gpsArrives()
        rule.show(1f) {
            LiveCompassScreen(
                location = location::lastLocation, visible = true, hasPermission = true, staleAfterMs = 30_000, target = null,
                onAllowLocation = {}, onClose = {},
            )
        }
        rule.onNodeWithText("50,33560", substring = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("Genauigkeit ± 6 m").assertIsDisplayed()
        rule.onNodeWithText("Suche GPS-Signal …").assertDoesNotExist()
    }

    @Test
    fun myLocationBecomesTheStartOfTheRoute() {
        gpsArrives()
        val scope = TestScope()
        val planner = PlannerController(
            context = app,
            scope = scope,
            routing = RoutingData(app, scope, dir = Files.createTempDirectory("tiles").toFile()),
            saveRoute = { _, _, _ -> error("hier wird nichts gespeichert") },
            showPlan = { _, _, _ -> },
            shareFile = { _, _ -> },
            onMessage = {},
        )
        planner.open()
        planner.actions({ location.lastPosition() }, noHint()).onUseLocation()
        assertEquals(listOf(here), planner.plan.points)
        assertNull("keine Meldung „Standort noch nicht bekannt“", planner.notice)
    }

    @Test
    fun recordingDoesNotWaitForGpsForever() {
        gpsArrives()
        val now = 1_700_000_000_000L
        val track = RecordingRules.start(now, RecordingProfile.WALK, "Runde").copy(id = 1)
        val points = listOf(TrackPointEntity(trackId = 1, lat = here.lat, lon = here.lon, timeMillis = now, altitudeM = null, segment = 0))
        val ui = recordingUi(
            track, points, now + 5_000, RecordingStatus(null), precise = true, locationOn = location.locationOn, freshFix = fixNow() == FixState.FRESH,
        ) as RecordingUi.Active
        assertFalse("„Warte auf GPS“ trotz laufender Aufzeichnung", ui.waitingForGps)
        rule.show(1f) { MapScreen(View(app), MapScreenState(hasMap = false, follow = FollowState.OFF, recording = ui), MapScreenActions({})) }
        rule.onNodeWithText("0:05", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Warte auf GPS", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun hiddenAppStopsMeasuring() {
        gpsArrives()
        location.setStarted(false)
        assertEquals("im Hintergrund darf nichts weitermessen", 0, shadowOf(manager).getLocationUpdateListeners(LocationManager.GPS_PROVIDER).size)
    }
}

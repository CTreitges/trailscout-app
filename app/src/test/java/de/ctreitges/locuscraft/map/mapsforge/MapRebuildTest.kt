package de.ctreitges.locuscraft.map.mapsforge

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.map.LastMapView
import de.ctreitges.locuscraft.map.MapBounds
import de.ctreitges.locuscraft.map.MapCamera
import de.ctreitges.locuscraft.map.MapKind
import de.ctreitges.locuscraft.map.MapPosition
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.map.RotationMode
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mapsforge.core.model.LatLong
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.math.abs
import kotlin.math.pow

/**
 * TF-BLANKMAP (Abnahme F13): Nach einem Wechsel der Schriftgröße blieb die OpenAndroMaps-Karte beim Folgen leer. Hier
 * läuft der Neuaufbau in der Reihenfolge von MainActivity mit dem echten Kartenmotor, seinem Zeichen- und seinem
 * Animations-Thread; geprüft wird das Bild, das auf dem Bildschirm ankommt. Die Karte hat keine Datei, gezeichnet
 * werden nur die eigenen Ebenen: Ob ein Bild freigegeben wird, hängt nicht an den Kacheln.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-xxhdpi")
class MapRebuildTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val source = MapSource.OpenAndroMaps(emptyList(), theme = null)
    private val here = GeoPoint(50.3356, 6.9475)
    private val nearby = GeoPoint(50.3400, 6.9600)
    private lateinit var engine: MapsforgeEngine
    private lateinit var location: LocationController

    /** Steht „Punkt auf der Karte“ (das Fadenkreuz)? */
    private var cross = false

    /** Gebiet der Karte; nur wenn die App es kennt, wartet das erste Folgen auf eine frische Position. */
    private var bounds: MapBounds? = null
    private val view get() = engine.view as GestureMapView
    private val camera get() = view.model.mapViewPosition

    /** Lage des Bildes, das zuletzt auf den Bildschirm kam; null = noch keines (die Karte ist leer). */
    private val shown get() = view.model.frameBufferModel.mapPosition

    @Before
    fun freshFix() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val manager = shadowOf(app.getSystemService(LocationManager::class.java))
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        manager.setLastKnownLocation(
            LocationManager.GPS_PROVIDER,
            Location(LocationManager.GPS_PROVIDER).apply {
                latitude = here.lat
                longitude = here.lon
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            },
        )
    }

    @After
    fun close() = engine.onDestroy()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** onCreate (Karte laden, Ansicht einhängen), onStart, onResume; erst danach läuft die Warteschlange. */
    private fun open(saved: Bundle?, restore: MapPosition?, moveCamera: Boolean = false) =
        build(saved) { it.showMap(source, moveCamera, restore) }.also { idle() }

    /** Wie [open], aber die Warteschlange läuft noch nicht: Die Karte hat sich noch nicht bereit gemeldet. */
    private fun build(saved: Bundle?, show: (MapCamera) -> Unit): MapCamera {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        engine = MapsforgeEngine(activity, MapsforgeStage.ICON_PX, 72f)
        location = LocationController(activity, engine, saved, crossStands = { cross }) { bounds }
        val mapCamera = MapCamera(activity, engine, location)
        show(mapCamera)
        activity.setContentView(engine.view)
        location.setStarted(true)
        location.refreshAccess()
        return mapCamera
    }

    /** Zwei Neuaufbauten aus [saved]; den ersten beendet Android, bevor sich die Karte bereit gemeldet hat. */
    private fun rebuildTwice(saved: Bundle?) {
        val first = build(saved) { it.open(source, saved) }
        val again = Bundle()
        first.saveState(again)
        location.saveState(again)
        engine.onDestroy()
        build(again) { it.open(source, again) }
        idle()
    }

    /** Was MainActivity beim Beenden mit gezeigter Karte sichert. */
    private fun leftAt(view: MapPosition, kind: MapKind = MapKind.MAPSFORGE, following: Boolean = true) = rebuilt(following).apply {
        putString(MapCamera.KEY_ENGINE, kind.name)
        putDoubleArray(MapCamera.KEY_CAMERA, doubleArrayOf(view.center!!.lat, view.center!!.lon, view.zoom, view.bearing))
    }

    private fun rebuilt(following: Boolean = true) = Bundle().apply { putBoolean(LocationController.KEY_FOLLOWING, following) }

    /** Zeichnet wie der Bildschirm weiter: mindestens [ms] Testuhr, danach bis [done], höchstens 10 Sekunden. */
    private fun draw(ms: Int, done: () -> Boolean = { true }) {
        val screen = Canvas(Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888))
        val end = System.nanoTime() + 10_000_000_000
        var clock = 0
        while (clock < ms || (!done() && System.nanoTime() < end)) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            clock += 20
            view.draw(screen)
            Thread.sleep(20)
        }
    }

    private fun state() = "Bild ${shown?.let { "Stufe ${it.zoomLevel} bei ${it.latLong}" } ?: "keines"}, Karte Stufe ${camera.zoomLevel} " +
        "bei ${camera.center}, Maßstab ${camera.scaleFactor} statt ${2.0.pow(camera.zoomLevel.toInt())}, folgt ${location.following}"

    private fun near(a: LatLong, b: GeoPoint) = abs(a.latitude - b.lat) <= 1e-4 && abs(a.longitude - b.lon) <= 1e-4

    /**
     * Auf dem Bildschirm steht die Karte mit App-Zoom [zoom] und Mitte [center]; nichts hält das nächste Bild auf. Wartet
     * darauf, länger als jede Zoom-Animation (250 ms) und das Gleiten (800 ms): Das Ergebnis muss bleiben.
     */
    private fun assertShows(center: GeoPoint, zoom: Double) {
        val fits = { camera.scaleFactor == 2.0.pow(camera.zoomLevel.toInt()) }
        val zoomed = { abs(checkNotNull(engine.position()).zoom - zoom) <= 0.5 }
        val framed = { shown?.let { it.zoomLevel == camera.zoomLevel && near(it.latLong, center) } ?: false }
        draw(1_000) { fits() && zoomed() && framed() }
        assertTrue("Maßstab passt zur Stufe: ${state()}", fits())
        assertTrue("Zoom $zoom erwartet: ${state()}", zoomed())
        assertTrue("Karte bleibt leer: ${state()}", shown != null)
        assertTrue("Bild in dieser Stufe mit Mitte $center erwartet: ${state()}", framed())
    }

    /** F13: Schriftgröße, Drehen, Hell/Dunkel beim Folgen, mit einer anderen Zoomstufe als der fürs Folgen. */
    @Test
    fun rebuildWhileFollowingShowsTheMapAgain() {
        open(rebuilt(), restore = MapPosition(here, 17.0))
        assertShows(here, 17.0)
        assertTrue("folgt weiter", location.following)
    }

    /** Wechsel PMTiles → OpenAndroMaps und Rückkehr nach Prozessende: ebenso, nur mit Sprung-Regel. */
    @Test
    fun switchingTheMapKindWhileFollowingShowsTheMap() {
        open(rebuilt(), restore = MapPosition(here, 14.0), moveCamera = true)
        assertShows(here, 14.0)
        assertTrue("folgt weiter", location.following)
    }

    @Test
    fun rebuildWithoutFollowingKeepsTheView() {
        open(rebuilt(following = false), restore = MapPosition(nearby, 12.0, bearing = 30.0))
        assertShows(nearby, 12.0)
        assertEquals(30.0, engine.position()!!.bearing, 0.1)
    }

    /** Kaltstart mit frischer Position: erst die zuletzt gesehene Ansicht, dann Folgen; der Zoom des Nutzers bleibt. */
    @Test
    fun coldStartFollowsInTheZoomTheUserLeft() {
        LastMapView.save(app, MapPosition(nearby, 17.0))
        open(saved = null, restore = null, moveCamera = true)
        assertShows(here, 17.0)
        assertTrue("folgt", location.following)
    }

    /** Erster Start, noch keine gemerkte Lage: wie bisher der Standort in Wanderansicht. */
    @Test
    fun firstStartFollowsInTheHikingZoom() {
        assertEquals("nichts gemerkt", null, LastMapView.load(app))
        open(saved = null, restore = null, moveCamera = true)
        assertShows(here, 15.0)
        assertTrue("folgt", location.following)
    }

    /** Weit herausgezoomt verlassen: Folgen holt wie bisher auf Wanderansicht. */
    @Test
    fun coldStartFromFarOutZoomsInToFollow() {
        LastMapView.save(app, MapPosition(nearby, 8.0))
        open(saved = null, restore = null, moveCamera = true)
        assertShows(here, 15.0)
    }

    /** Drehen und gleich darauf Hell/Dunkel: Die erste neue Karte kam nie dazu, sich bereit zu melden. */
    @Test
    fun twoQuickRebuildsKeepTheViewAndFollowing() {
        rebuildTwice(leftAt(MapPosition(here, 17.0)))
        assertShows(here, 17.0)
        assertTrue("folgt weiter", location.following)
    }

    @Test
    fun twoQuickRebuildsKeepAViewTurnedByHand() {
        val saved = leftAt(MapPosition(nearby, 12.0, bearing = 30.0), following = false)
        saved.putString(LocationController.KEY_ROTATION, RotationMode.FREE.name)
        rebuildTwice(saved)
        assertShows(nearby, 12.0)
        assertEquals(30.0, engine.position()!!.bearing, 0.1)
        assertEquals(RotationMode.FREE, location.rotation)
        assertFalse("folgt nicht", location.following)
    }

    /** Andere Kartenart gewählt und gleich gedreht: Die Lage der vorigen Karte kommt trotzdem an. */
    @Test
    fun aRebuildRightAfterSwitchingTheMapKindKeepsTheView() {
        rebuildTwice(leftAt(MapPosition(here, 14.0), kind = MapKind.PMTILES))
        assertShows(here, 14.0)
        assertTrue("folgt weiter", location.following)
    }

    /** App geöffnet und gleich gedreht: weiter wie beim Kaltstart. */
    @Test
    fun aRebuildRightAfterTheStartStillOpensWhereTheUserLeft() {
        LastMapView.save(app, MapPosition(nearby, 17.0))
        rebuildTwice(saved = null)
        assertShows(here, 17.0)
        assertTrue("folgt", location.following)
    }

    private fun allowLocation(allowed: Boolean) = shadowOf(app).run {
        val both = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (allowed) grantPermissions(*both) else denyPermissions(*both)
    }

    /** Neuaufbau, während das Fadenkreuz an [nearby] steht; [meanwhile] geschieht, solange es keine Activity gibt. */
    private fun rebuildWithCross(before: MapCamera, meanwhile: () -> Unit): MapCamera {
        val saved = Bundle()
        before.saveState(saved, crosshair = nearby)
        location.saveState(saved)
        engine.onDestroy()
        meanwhile()
        return build(saved) { it.open(source, saved) }.also { idle() } // onResume liest die Erlaubnis, die Karte lädt noch
    }

    /** Standort in den Android-Einstellungen zum ersten Mal erlaubt und dort gedreht: Die Karte sprang vom Kreuz zum Standort. */
    @Test
    fun firstPermissionDuringARebuildKeepsTheMapUnderTheCross() {
        allowLocation(false)
        val first = open(saved = null, restore = MapPosition(nearby, 16.0))
        cross = true
        rebuildWithCross(first) { allowLocation(true) }
        assertShows(nearby, 16.0)
        assertFalse("folgt nicht", location.following)
        assertFalse("und wartet auch nicht darauf", location.waitingForStartFix)
    }

    /** Dasselbe, und die erste neue Karte kam nie dazu, sich bereit zu melden. */
    @Test
    fun firstPermissionDuringTwoQuickRebuildsKeepsTheMapUnderTheCross() {
        allowLocation(false)
        val first = open(saved = null, restore = MapPosition(nearby, 16.0))
        cross = true
        val saved = Bundle()
        first.saveState(saved, crosshair = nearby)
        location.saveState(saved)
        engine.onDestroy()
        allowLocation(true)
        rebuildWithCross(build(saved) { it.open(source, saved) }) {}
        assertShows(nearby, 16.0)
        assertFalse("folgt nicht", location.following)
    }

    /** Dieselbe Erlaubnis ohne Neuaufbau, die Karte ist längst da. */
    @Test
    fun firstPermissionWithTheMapReadyKeepsTheMapUnderTheCross() {
        allowLocation(false)
        open(saved = null, restore = MapPosition(nearby, 16.0))
        cross = true
        allowLocation(true)
        location.refreshAccess()
        assertShows(nearby, 16.0)
        assertFalse("folgt nicht", location.following)
    }

    /** Ohne Fadenkreuz bleibt es, wie es war: Die erste Erlaubnis bringt die Karte zum Standort. */
    @Test
    fun firstPermissionWithoutTheCrossFollows() {
        allowLocation(false)
        val first = open(saved = null, restore = MapPosition(nearby, 16.0))
        rebuildWithCross(first) { allowLocation(true) }
        assertShows(here, 16.0)
        assertTrue("folgt", location.following)
    }

    /** Am Fadenkreuz selbst auf „Folgen“ getippt: Das gilt auch nach dem Drehen, auch nach zweimal schnell. */
    @Test
    fun followingChosenAtTheCrossSurvivesRebuilds() {
        val first = open(saved = null, restore = MapPosition(here, 16.0))
        cross = true
        assertTrue("folgt", location.following)
        val saved = Bundle()
        first.saveState(saved, crosshair = here)
        location.saveState(saved)
        engine.onDestroy()
        rebuildWithCross(build(saved) { it.open(source, saved) }) {}
        assertTrue("folgt weiter", location.following)
        assertShows(here, 16.0)
    }

    /** Gebiet bekannt, die letzte Position ist [ageS] Sekunden alt: So lange kam keine neue. */
    private fun withoutFix(ageS: Long = 40) {
        bounds = MapBounds(west = 6.0, south = 50.0, east = 8.0, north = 51.0)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(ageS))
    }

    /** Eine frische Position kommt an, und die App sieht wie alle zwei Sekunden nach, ob sie jetzt folgen soll. */
    private fun fixArrives() {
        val fix = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = here.lat
            longitude = here.lon
            accuracy = 5f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        shadowOf(app.getSystemService(LocationManager::class.java)).simulateLocation(fix)
        idle()
        runBlocking { withTimeoutOrNull(100) { location.watchFix() } }
        idle()
    }

    /** Mit einem Finger verschoben, ohne Schwung am Ende: Das Gleiten danach endet mit der angehaltenen Testuhr nie. */
    private fun pan() {
        val down = SystemClock.uptimeMillis()
        val steps = listOf(MotionEvent.ACTION_DOWN to 1_500f, MotionEvent.ACTION_MOVE to 1_400f, MotionEvent.ACTION_MOVE to 1_200f, MotionEvent.ACTION_CANCEL to 1_200f)
        steps.forEachIndexed { i, (action, y) ->
            val event = MotionEvent.obtain(down, down + i * 200L, action, 600f, y, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
        idle()
    }

    private fun wish() = "folgt ${location.following}, wartet ${location.waitingForStartFix}"

    /** Am Fadenkreuz selbst auf „Folgen“ getippt, dann im Wald ohne Empfang zweimal gedreht: Mit der nächsten Position folgt die Karte wieder. */
    @Test
    fun followingChosenAtTheCrossSurvivesTwoRebuildsWithoutAFix() {
        var camera = open(saved = null, restore = MapPosition(here, 16.0))
        cross = true
        assertTrue("folgt", location.following)
        withoutFix()
        for (turn in 1..3) {
            camera = rebuildWithCross(camera) {}
            assertEquals("nach dem Drehen $turn", "folgt false, wartet true", wish())
        }
        fixArrives()
        assertEquals("Position da", "folgt true, wartet false", wish())
        assertShows(here, 16.0)
    }

    /** Wer zwischen den Drehungen die Karte verschiebt, hat „Folgen“ ausgeschaltet: Es bleibt aus. */
    @Test
    fun movingTheMapBetweenRebuildsWithoutAFixEndsTheWish() {
        val first = open(saved = null, restore = MapPosition(here, 16.0))
        cross = true
        withoutFix()
        val second = rebuildWithCross(first) {}
        assertEquals("nach dem Drehen", "folgt false, wartet true", wish())
        pan()
        rebuildWithCross(second) {}
        fixArrives()
        assertEquals("folgt false, wartet false", wish())
        assertShows(nearby, 16.0)
    }

    /** „Folgen“ war schon vor dem ersten Drehen aus. */
    @Test
    fun followingTurnedOffStaysOffAfterTwoRebuildsWithoutAFix() {
        val first = open(saved = null, restore = MapPosition(here, 16.0))
        pan()
        assertEquals("Karte verschoben", "folgt false, wartet false", wish())
        cross = true
        withoutFix()
        rebuildWithCross(rebuildWithCross(first) {}) {}
        fixArrives()
        assertEquals("folgt false, wartet false", wish())
        assertShows(nearby, 16.0)
    }

    /** Nur die App wollte folgen und wartete noch, als das Fadenkreuz kam: Die Karte bleibt unter dem Kreuz stehen. */
    @Test
    fun theWishOfTheAppAloneDoesNotSurviveTheCross() {
        withoutFix()
        val first = open(saved = null, restore = MapPosition(nearby, 16.0))
        assertEquals("beim Start", "folgt false, wartet true", wish())
        cross = true
        rebuildWithCross(rebuildWithCross(first) {}) {}
        fixArrives()
        assertEquals("folgt false, wartet false", wish())
        assertShows(nearby, 16.0)
    }

    /** Jede andere Stelle, die die Lage setzt, während „+“ noch vergrößert. */
    @Test
    fun placingTheMapDuringAZoomShowsIt() {
        open(rebuilt(following = false), restore = MapPosition(here, 10.0))
        draw(500)
        engine.zoomBy(3)
        engine.setPosition(MapPosition(nearby, 16.0, bearing = 40.0))
        assertShows(nearby, 16.0)
        assertEquals(40.0, engine.position()!!.bearing, 0.1)
        val rotation = view.mapRotation
        assertEquals("Drehpunkt in der Bildmitte", view.width / 2f to view.height / 2f, rotation.px to rotation.py)
    }

    /** Ebenso, während die Karte noch zu einem Suchtreffer gleitet: Sie bleibt, wo sie zuletzt hingesetzt wurde. */
    @Test
    fun placingTheMapDuringAGlideStaysThere() {
        open(rebuilt(following = false), restore = MapPosition(here, 14.0))
        draw(500)
        engine.easeTo(GeoPoint(50.3500, 6.9900), 16.0, 600)
        idle()
        engine.moveTo(nearby, 13.0)
        assertShows(nearby, 13.0)
    }

    /** Die übrigen Fahrten lenken eine laufende selbst um: „+“, dann „Folgen“, dann ein Suchtreffer. */
    @Test
    fun ridesDuringAZoomShowTheMap() {
        open(rebuilt(following = false), restore = MapPosition(nearby, 9.0))
        draw(500)
        engine.zoomBy(1)
        location.follow()
        assertShows(here, 15.0)
        engine.zoomBy(2)
        location.stopFollowing()
        engine.easeTo(nearby, 14.0, 600)
        idle()
        assertShows(nearby, 14.0)
    }
}

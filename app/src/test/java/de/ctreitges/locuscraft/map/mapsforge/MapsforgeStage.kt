package de.ctreitges.locuscraft.map.mapsforge

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.map.MapOverlays
import de.ctreitges.locuscraft.map.MapPosition
import de.ctreitges.locuscraft.map.MapTap
import de.ctreitges.locuscraft.map.MapTapListener
import de.ctreitges.locuscraft.map.WebMercator
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rotation
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.layer.Layer
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * Der echte Kartenmotor ohne Kartendatei, so groß wie das Fenster des Test-Handys: langes Tippen kommt als
 * Berührung an, die Ebenen zeichnet Mapsforge im eigenen Thread. [inspect] sieht jedes Bild, nachdem alle Ebenen gezeichnet
 * sind; der zweite Wert rechnet eine Stelle der Karte in Bildpunkte dieses Bildes um.
 */
internal class MapsforgeStage(private val inspect: (canvas: Canvas, at: (GeoPoint) -> PointF) -> Unit = { _, _ -> }) {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val engine = MapsforgeEngine(activity, ICON_PX, 72f)
    private val view = engine.view as GestureMapView
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var pressed: GeoPoint? = null
    private var tapped: Long? = null
    val layers get() = engine.layers

    /** Was auf dem Bildschirm steht, so groß wie die Kartenansicht; [render] zeichnet es neu. */
    var screen: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        private set

    /** Wo [point] auf [screen] liegt, vom Kartenmotor gerechnet. */
    fun onScreen(point: GeoPoint): Point = view.mapViewProjection.toPixels(LatLong(point.lat, point.lon), true)

    init {
        activity.setContentView(view)
        idle()
        engine.setPosition(MapPosition(CENTER, 14.0, 0.0))
        idle()
        view.layerManager.layers.add(object : Layer() {
            override fun draw(box: BoundingBox, zoom: Byte, canvas: org.mapsforge.core.graphics.Canvas, topLeft: Point, rotation: Rotation?) {
                val size = MercatorProjection.getMapSize(zoom, displayModel.tileSize).toDouble()
                inspect(AndroidGraphicFactory.getCanvas(canvas)) {
                    PointF((WebMercator.x(it.lon) * size - topLeft.x).toFloat(), (WebMercator.y(it.lat) * size - topLeft.y).toFloat())
                }
            }
        })
        engine.setTapListener(object : MapTapListener {
            override fun onLongPress(point: GeoPoint) {
                pressed = point
            }
            override fun onTap(tap: MapTap): Boolean {
                tapped = tap.pointId()
                return true
            }
        })
    }

    /** Hält die Ebenen mit [lib] aktuell, wie MainActivity. */
    fun follow(lib: LibraryDao, selected: Flow<Long?> = flowOf(null)) = MapOverlays(engine.layers).sync(scope, lib, selected)

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun render() {
        idle()
        if (screen.width != view.width || screen.height != view.height) {
            screen = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        }
        screen.eraseColor(0)
        view.draw(Canvas(screen))
    }

    /** Lässt den Zeichen-Thread arbeiten, bis [done]; höchstens 10 Sekunden. */
    fun drawUntil(done: () -> Boolean): Boolean {
        val end = System.nanoTime() + 10_000_000_000
        while (System.nanoTime() < end) {
            render()
            if (done()) return true
            Thread.sleep(20)
        }
        return false
    }

    /** Zeichnet eine feste Zahl Bilder lang weiter, um zu zeigen, dass etwas ausbleibt. */
    fun drawOn() = repeat(25) {
        render()
        Thread.sleep(20)
    }

    /** Hält den Finger an der Stelle ([x], [y]) des Bildschirms, bis die Karte langes Tippen meldet. */
    fun longPress(x: Float, y: Float): GeoPoint {
        drawOn() // erst ein gezeichnetes Bild hat die Lage, aus der die Geste ihre Stelle rechnet
        pressed = null
        val start = SystemClock.uptimeMillis()
        view.onTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(900))
        view.onTouchEvent(MotionEvent.obtain(start, start + 900, MotionEvent.ACTION_UP, x, y, 0))
        return checkNotNull(pressed) { "langes Tippen kam nicht an" }
    }

    /** Weltgröße in Bildpunkten bei der aktuellen Zoomstufe. */
    val mapSize get() = MercatorProjection.getMapSize(view.model.mapViewPosition.zoomLevel, view.model.displayModel.tileSize).toDouble()

    /** Meldet einen kurzen Tipp auf [at] wie Mapsforge: Id des Punkts, den die Karte darunter findet. */
    fun tap(at: GeoPoint): Long? {
        tapped = null
        view.layerManager.layers.filterIsInstance<TapLayer>().single().onTap(LatLong(at.lat, at.lon), null, null)
        return tapped
    }

    fun close() {
        scope.cancel()
        engine.onDestroy()
    }

    companion object {
        const val ICON_PX = 120
        val CENTER = GeoPoint(50.3356, 6.9475)
    }
}

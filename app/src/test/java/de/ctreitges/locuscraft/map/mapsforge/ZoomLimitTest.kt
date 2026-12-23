package de.ctreitges.locuscraft.map.mapsforge

import android.app.Application
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.MapPosition
import org.robolectric.annotation.Config
import kotlin.math.pow

/**
 * Todo 01a25a74-0228: Starkes Reinzoomen ruckelt. Zieht man auf der OpenAndroMaps-Karte mit zwei
 * Fingern über die größte Zoomstufe hinaus, vergrößerte Mapsforge das Kartenbild ohne Grenze
 * (`TouchGestureHandler.onScale` → `MapViewPosition.setScaleFactorAdjustment`, 0.25.0) und sprang erst beim Loslassen
 * auf die größte Stufe zurück. Geprüft mit echten Berührungs-Ereignissen durch die Gestenerkennung von Mapsforge.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ZoomLimitTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var view: GestureMapView
    private val position get() = view.model.mapViewPosition

    @Before
    fun setUp() {
        MapsforgeGraphics.init(app)
        view = GestureMapView(app)
        view.setZoomLevelMin(MIN)
        view.setZoomLevelMax(MAX)
        view.layout(0, 0, WIDTH, HEIGHT)
    }

    @After
    fun tearDown() = view.destroyAll()

    private fun startAt(zoom: Byte) = position.setMapPosition(MapPosition(LatLong(50.3356, 6.9475), zoom), false)

    /** Zwei Finger mittig, waagerecht von [fromSpan] auf [toSpan] Bildpunkte Abstand; heben mit [lift]. */
    private inner class Pinch(fromSpan: Float, private val toSpan: Float) {
        private val down = SystemClock.uptimeMillis()
        private var time = down

        init {
            send(MotionEvent.ACTION_DOWN, fromSpan, 1)
            send(SECOND_FINGER or MotionEvent.ACTION_POINTER_DOWN, fromSpan, 2)
            for (i in 1..STEPS) send(MotionEvent.ACTION_MOVE, fromSpan + (toSpan - fromSpan) * i / STEPS, 2)
        }

        fun lift() {
            send(SECOND_FINGER or MotionEvent.ACTION_POINTER_UP, toSpan, 2)
            send(MotionEvent.ACTION_UP, toSpan, 1)
        }

        private fun send(action: Int, span: Float, pointers: Int) {
            val props = Array(pointers) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coords = Array(pointers) {
                MotionEvent.PointerCoords().apply {
                    x = WIDTH / 2f + (if (it == 0) -span else span) / 2
                    y = HEIGHT / 2f
                    pressure = 1f
                    size = 1f
                }
            }
            val e = MotionEvent.obtain(down, time, action, pointers, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            view.onTouchEvent(e)
            e.recycle()
            time += 16
        }
    }

    /** Gegenprobe: unterhalb der Grenze vergrößert der Pinch wie bisher (der Test fährt wirklich die Geste). */
    @Test
    fun pinchBelowTheMaximumStillZooms() {
        startAt(16)
        Pinch(400f, 800f)
        assertTrue("Vergrößerung ${position.scaleFactor / 2.0.pow(16)}", position.scaleFactor > 1.5 * 2.0.pow(16))
    }

    @Test
    fun pinchBeyondTheMaximumStopsAtTheMaximum() {
        startAt(MAX)
        Pinch(300f, 1200f) // vierfach
        assertEquals(2.0.pow(MAX.toInt()), position.scaleFactor, 1e-3)
    }

    @Test
    fun pinchFromBelowEndsAtTheMaximumWithoutOvershoot() {
        startAt((MAX - 1).toByte())
        val pinch = Pinch(300f, 1200f) // vierfach: eine Stufe erlaubt, eine darüber
        assertEquals(2.0.pow(MAX.toInt()), position.scaleFactor, 1e-3)
        pinch.lift()
        assertEquals(MAX, position.zoomLevel)
    }

    /** TF-BLANKMAP: zwei Finger greifen zu, während „+“ noch vergrößert; danach passen Maßstab und Stufe. */
    @Test
    fun pinchDuringAZoomStillFitsAfterwards() {
        startAt(10)
        position.zoomBy(3)
        Pinch(400f, 800f).lift()
        Thread.sleep(600)
        assertEquals(2.0.pow(position.zoomLevel.toInt()), position.scaleFactor, 0.0)
    }

    private companion object {
        const val MIN: Byte = 3
        const val MAX: Byte = 20
        const val WIDTH = 1080
        const val HEIGHT = 2000
        const val STEPS = 12
        const val SECOND_FINGER = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
    }
}

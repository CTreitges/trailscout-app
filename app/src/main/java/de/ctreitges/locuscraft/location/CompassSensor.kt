package de.ctreitges.locuscraft.location

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import de.ctreitges.locuscraft.compass.Compass
import kotlin.math.abs

/**
 * Kompass-Sensor für den GPS-/Kompass-Bildschirm: Rotationsvektor → Richtung der Handy-Oberkante in Grad (0 = geografisch
 * Nord). Die Missweisung (Eifel ≈ 2–3° Ost) wird mit der Position aus [GeomagneticField] ausgeglichen, damit Pfeil und
 * Peilung zum Ziel (geografisch) zusammenpassen. Ohne Rotationsvektor ([available] false) nimmt der Bildschirm den GPS-Kurs.
 *
 * Bewusst eigener Listener statt MapLibres Kompass: der hängt an der Karte und am Drehmodus (Fahrtrichtung = GPS-Kurs).
 */
// Context7: Android SensorManager — getRotationMatrixFromVector, remapCoordinateSystem (Kompass bei Surface.ROTATION_90:
// AXIS_Y, AXIS_MINUS_X; Kamera-Achse AXIS_X, AXIS_Z), getOrientation (values[0] = Azimut gegen magnetisch Nord, −π…π,
// values[1] = Neigung), GeomagneticField.declination.
class CompassSensor(context: Context, private val displayRotation: () -> Int) {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    /** Gibt es einen Rotationsvektor-Sensor? */
    val available: Boolean get() = sensor != null

    private var declination = 0f
    private var smoothed: Double? = null
    private var upright = false
    private var onHeading: ((Double, Boolean) -> Unit)? = null
    private var accuracy = SensorManager.SENSOR_STATUS_ACCURACY_HIGH

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val reading = azimuth(event.values, displayRotation(), upright)
            upright = reading.upright
            val heading = Compass.smooth(smoothed, reading.degrees + declination)
            smoothed = heading
            accuracy = event.accuracy
            onHeading?.invoke(heading, isUnreliable())
        }

        override fun onAccuracyChanged(s: Sensor, newAccuracy: Int) {
            accuracy = newAccuracy
        }
    }

    private fun isUnreliable() =
        accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE

    /** Anmelden; [onHeading] bekommt Richtung und „ungenau“ (Kalibrieren nötig). Ohne Sensor geschieht nichts. */
    fun start(onHeading: (heading: Double, unreliable: Boolean) -> Unit) {
        val s = sensor ?: return
        this.onHeading = onHeading
        smoothed = null
        upright = false
        manager?.registerListener(listener, s, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        manager?.unregisterListener(listener)
        onHeading = null
    }

    /** Richtung gegen magnetisch Nord in Grad (0 … 360) und ob sie aus der Rückseite (aufrecht) kommt. */
    data class Reading(val degrees: Double, val upright: Boolean)

    companion object {
        /** Ab dieser Neigung gilt das Handy als aufrecht gehalten (wie beim Fotografieren) … */
        const val UPRIGHT_PITCH_DEG = 65.0

        /** … und erst unter dieser wieder als flach: kein Hin- und Herspringen an der Grenze. */
        const val FLAT_PITCH_DEG = 55.0

        /**
         * Flach gehalten zählt die Oberkante; aufrecht gehalten ist deren waagerechter Anteil fast null, und schon eine
         * leichte Seitenneigung dreht den Wert um bis zu 90° (Review PR #29) — dann zählt die Blickrichtung der Rückseite
         * (Kamera-Achse). Gerade gehalten zeigen beide beim Wechsel in dieselbe Richtung; [wasUpright] gibt der Grenze
         * Abstand (65° hin, 55° zurück).
         */
        fun azimuth(rotationVector: FloatArray, displayRotation: Int, wasUpright: Boolean = false): Reading {
            val rotation = FloatArray(9)
            SensorManager.getRotationMatrixFromVector(rotation, rotationVector)
            val flat = when (displayRotation) {
                Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
            }
            val orientation = orientation(rotation, flat)
            val pitch = abs(Math.toDegrees(orientation[1].toDouble()))
            val upright = pitch > if (wasUpright) FLAT_PITCH_DEG else UPRIGHT_PITCH_DEG
            if (!upright) return Reading(toDegrees(orientation[0]), upright = false)
            val camera = when (displayRotation) {
                Surface.ROTATION_90 -> SensorManager.AXIS_Z to SensorManager.AXIS_MINUS_X
                Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Z
                Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Z to SensorManager.AXIS_X
                else -> SensorManager.AXIS_X to SensorManager.AXIS_Z
            }
            return Reading(toDegrees(orientation(rotation, camera)[0]), upright = true)
        }

        private fun orientation(rotation: FloatArray, axes: Pair<Int, Int>): FloatArray {
            val remapped = FloatArray(9)
            SensorManager.remapCoordinateSystem(rotation, axes.first, axes.second, remapped)
            return SensorManager.getOrientation(remapped, FloatArray(3))
        }

        private fun toDegrees(radians: Float): Double = (Math.toDegrees(radians.toDouble()) + 360.0) % 360.0
    }

    /** Missweisung für diese Position (einmal je neuer Position reicht, sie ändert sich nur über Kilometer). */
    fun setPosition(lat: Double, lon: Double, altitudeM: Double, timeMillis: Long) {
        declination = GeomagneticField(lat.toFloat(), lon.toFloat(), altitudeM.toFloat(), timeMillis).declination
    }
}

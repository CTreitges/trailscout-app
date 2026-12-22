package de.ctreitges.locuscraft.map.maplibre

import de.ctreitges.locuscraft.location.HeadingEngine
import de.ctreitges.locuscraft.location.HeadingListener
import de.ctreitges.locuscraft.location.HeadingSensor
import org.maplibre.android.location.CompassEngine
import org.maplibre.android.location.CompassListener

// Context7: MapLibre Native Android — location-component.md (CameraMode, RenderMode.COMPASS); CompassEngine/CompassListener
// und setCompassEngine gegen android-sdk 13.8.0 (javap) geprüft.

/** MapLibres eigener Kompass (Sensor) als Richtungsgeber für die [HeadingEngine]. */
class MapLibreCompassSensor(private val compass: CompassEngine) : HeadingSensor {
    private val wrapped = HashMap<HeadingListener, CompassListener>()

    override fun addListener(listener: HeadingListener) {
        if (listener in wrapped) return // zweite Hülle bliebe sonst nach dem Abmelden am Sensor hängen
        val compassListener = object : CompassListener {
            override fun onCompassChanged(userHeading: Float) = listener.onHeading(userHeading)
            override fun onCompassAccuracyChange(compassStatus: Int) = listener.onAccuracy(compassStatus)
        }
        wrapped[listener] = compassListener
        compass.addCompassListener(compassListener)
    }

    override fun removeListener(listener: HeadingListener) {
        wrapped.remove(listener)?.let { compass.removeCompassListener(it) }
    }

    override val lastAccuracy: Int get() = compass.lastAccuracySensorStatus
}

/**
 * Die [HeadingEngine] als Kompass der Standort-Komponente: So dreht MapLibre Pfeil und Karte im Kamera-Modus „Kompass“
 * selbst und animiert dabei weich (jede Kamerafahrt der App beendete in MapLibre das Folgen).
 */
class HeadingCompass(private val engine: HeadingEngine) : CompassEngine {
    private val wrapped = HashMap<CompassListener, HeadingListener>()

    override fun addCompassListener(compassListener: CompassListener) {
        if (compassListener in wrapped) return // wie oben: eine Hülle je Zuhörer
        val listener = object : HeadingListener {
            override fun onHeading(heading: Float) = compassListener.onCompassChanged(heading)
            override fun onAccuracy(status: Int) = compassListener.onCompassAccuracyChange(status)
        }
        wrapped[compassListener] = listener
        engine.addListener(listener)
    }

    override fun removeCompassListener(compassListener: CompassListener) {
        wrapped.remove(compassListener)?.let { engine.removeListener(it) }
    }

    override fun getLastHeading(): Float = engine.lastHeading

    override fun getLastAccuracySensorStatus(): Int = engine.lastAccuracy
}

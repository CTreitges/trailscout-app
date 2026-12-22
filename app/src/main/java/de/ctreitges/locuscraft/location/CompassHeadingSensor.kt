package de.ctreitges.locuscraft.location

import android.hardware.SensorManager

/**
 * Der Kompass-Sensor der App ([CompassSensor], geografisch Nord) als Richtungsgeber für die [HeadingEngine] — für
 * Kartenmotoren ohne eigenen Kompass (Mapsforge). Der Sensor läuft nur, solange jemand zuhört. [start] und [stop]
 * sind die gleichnamigen Funktionen des Sensors (`CompassHeadingSensor(compass::start, compass::stop)`).
 */
class CompassHeadingSensor(
    private val start: (onHeading: (heading: Double, unreliable: Boolean) -> Unit) -> Unit,
    private val stop: () -> Unit,
) : HeadingSensor {
    private val listeners = mutableListOf<HeadingListener>()

    override var lastAccuracy: Int = SensorManager.SENSOR_STATUS_ACCURACY_HIGH
        private set

    override fun addListener(listener: HeadingListener) {
        if (listener in listeners) return
        listeners += listener
        if (listeners.size == 1) start(::onReading)
    }

    override fun removeListener(listener: HeadingListener) {
        if (!listeners.remove(listener)) return
        if (listeners.isEmpty()) stop()
    }

    private fun onReading(heading: Double, unreliable: Boolean) {
        val accuracy = if (unreliable) SensorManager.SENSOR_STATUS_UNRELIABLE else SensorManager.SENSOR_STATUS_ACCURACY_HIGH
        val current = listeners.toList()
        if (accuracy != lastAccuracy) {
            lastAccuracy = accuracy
            current.forEach { it.onAccuracy(accuracy) }
        }
        current.forEach { it.onHeading(heading.toFloat()) }
    }
}

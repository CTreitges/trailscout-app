package de.ctreitges.locuscraft.location

import android.hardware.SensorManager
import de.ctreitges.locuscraft.map.CourseFix
import de.ctreitges.locuscraft.map.CourseTracker
import de.ctreitges.locuscraft.map.HeadingSource

/** Empfänger der Richtung (Grad, 0 = Norden) und der Sensor-Genauigkeit (Werte wie `SensorManager.SENSOR_STATUS_*`). */
interface HeadingListener {
    fun onHeading(heading: Float)
    fun onAccuracy(status: Int)
}

/** Kompass-Sensor als Richtungsgeber; den Sensor stellt der Kartenmotor (MapLibre: dessen eigener Kompass). */
interface HeadingSensor {
    fun addListener(listener: HeadingListener)
    fun removeListener(listener: HeadingListener)

    /** Zuletzt gemeldete Genauigkeit. */
    val lastAccuracy: Int
}

/**
 * Richtung für Standort-Pfeil und mitdrehende Karte: je nach [source] der Kompass-Sensor (hier nur durchgereicht) oder
 * der geglättete GPS-Kurs aus [CourseTracker]. Der Kartenmotor hört zu und dreht Pfeil und Karte selbst; die App bewegt
 * die Kamera dafür nicht von Hand. Ohne Kartenbibliothek, damit jeder Kartenmotor dieselbe Richtung bekommt.
 */
class HeadingEngine(private val sensor: HeadingSensor?) {
    private val listeners = mutableListOf<HeadingListener>()
    private var course = CourseTracker()

    /** Zuletzt gemeldete Richtung. */
    var lastHeading = 0f
        private set

    /**
     * Zuletzt gemeldete Richtung der aktuellen [source]; null, solange sie seit dem letzten Wechsel noch keine gemeldet
     * hat. Damit dreht „Folgen“ sofort, ohne eine Richtung der vorigen Quelle zu nehmen.
     */
    var currentHeading: Float? = null
        private set

    /**
     * Quelle umstellen. Beim Wechsel auf den GPS-Kurs beginnt der Kurs neu: ein Kurs von früher (anderer Modus, App im
     * Hintergrund) würde die Karte in eine alte Richtung drehen (Review PR #28). Bis zum ersten neuen Kurs bleibt die
     * Karte, wie sie ist.
     */
    var source: HeadingSource = HeadingSource.SENSOR
        set(value) {
            if (field == value) return
            field = value
            currentHeading = null
            if (value == HeadingSource.COURSE) course = CourseTracker()
        }

    private val sensorListener = object : HeadingListener {
        override fun onHeading(heading: Float) {
            if (source == HeadingSource.SENSOR) emit(heading)
        }

        override fun onAccuracy(status: Int) {
            listeners.toList().forEach { it.onAccuracy(status) }
        }
    }

    /** Neue GPS-Position; im Modus „Fahrtrichtung“ dreht der Kurs Pfeil und Karte (im Stand bleibt er stehen). */
    fun onLocation(fix: CourseFix) {
        val heading = course.update(fix) ?: return
        if (source == HeadingSource.COURSE) emit(heading.toFloat())
    }

    /** Der Sensor ist nur angemeldet, solange jemand zuhört. */
    fun addListener(listener: HeadingListener) {
        if (listeners.isEmpty()) sensor?.addListener(sensorListener)
        listeners += listener
    }

    fun removeListener(listener: HeadingListener) {
        listeners -= listener
        if (listeners.isEmpty()) {
            sensor?.removeListener(sensorListener)
            currentHeading = null // nach der Pause gilt erst eine neue Meldung (Prüfer PR #50)
        }
    }

    /** Genauigkeit der Richtung: der GPS-Kurs gilt als genau, sonst zählt der Sensor. */
    val lastAccuracy: Int
        get() = if (source == HeadingSource.COURSE || sensor == null) SensorManager.SENSOR_STATUS_ACCURACY_HIGH else sensor.lastAccuracy

    private fun emit(heading: Float) {
        lastHeading = heading
        currentHeading = heading
        listeners.toList().forEach { it.onHeading(heading) }
    }
}

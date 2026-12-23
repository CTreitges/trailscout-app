package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.track.GeoPoint

/** Nachgestellte Karte unter dem Fadenkreuz: Sie gleitet 600 ms lang, wird geschoben ([drag]) und folgt dem Standort ([walkTo]). */
class FakePlacingMap(start: GeoPoint?) : PlacingMap {
    var at: GeoPoint? = start
    var level by mutableDoubleStateOf(16.0)
    var scale by mutableDoubleStateOf(2.0)
    var following by mutableStateOf(false)
    var now = 1_000L
        private set
    var buzzed = 0
        private set
    private var gliding: GeoPoint? = null

    override fun center() = at
    override fun zoom() = level
    override fun metersPerPixel() = scale
    override fun widthPx() = 1_000

    override fun glideTo(point: GeoPoint, closer: Boolean) {
        following = false
        gliding = point
        if (closer) level = maxOf(level, 16.0)
    }

    override fun stopFollowing() {
        following = false
    }

    override fun buzz() {
        buzzed++
    }

    /** Halber Weg: Die Mitte liegt noch zwischen Start und Ziel. */
    fun halfWay() {
        val (from, to) = at!! to gliding!!
        now += 300
        at = GeoPoint((from.lat + to.lat) / 2, (from.lon + to.lon) / 2)
    }

    /** Angekommen, wie Mapsforge um [offLat] Grad neben der Stelle. */
    fun arrive(offLat: Double = 0.0) {
        now += 1_000
        gliding?.let { at = GeoPoint(it.lat + offLat, it.lon) }
        gliding = null
    }

    /** Der Nutzer schiebt die Karte. */
    fun drag(to: GeoPoint) {
        following = false
        gliding = null
        now += 2_000
        at = to
    }

    /** Neuer Standort: Nur beim Folgen zieht er die Karte mit. */
    fun walkTo(me: GeoPoint) {
        if (following) at = me
    }
}

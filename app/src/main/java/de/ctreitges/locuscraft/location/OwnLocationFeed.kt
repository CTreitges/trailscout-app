package de.ctreitges.locuscraft.location

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import de.ctreitges.locuscraft.map.newestLastKnownLocation
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Standort ohne Karte: [MapLocation] misst erst, wenn eine Karte geladen ist. Der Kompass und „Suche GPS“
 * ([DeviceLocation]) brauchen die Position auch auf einem Handy ohne Karte oder mit einer kaputten.
 */
class OwnLocationFeed(private val manager: LocationManager) {
    private var last: Location? = null
    private var listener: DetachableLocationListener? = null

    val fix: LocationFix?
        get() = last?.let { LocationFix(GeoPoint(it.latitude, it.longitude), if (it.hasAccuracy()) it.accuracy else null, it.time) }

    @SuppressLint("MissingPermission") // ohne Erlaubnis: SecurityException → keine Position
    fun start() {
        stop()
        last = manager.newestLastKnownLocation()
        val target = DetachableLocationListener(::onLocation).also { listener = it }
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                manager.requestLocationUpdates(provider, INTERVAL_MS, 0f, target, Looper.getMainLooper())
            } catch (_: IllegalArgumentException) { // Gerät ohne diesen Anbieter
            } catch (_: SecurityException) {
            }
        }
    }

    fun stop() {
        listener?.let {
            manager.removeUpdates(it)
            it.detach()
        }
        listener = null
    }

    /** Eine Netzwerk-Position ist ungenauer: Sie zählt nur, wenn seit [GPS_PRIORITY_NS] kein GPS kam. */
    private fun onLocation(new: Location) {
        val old = last
        val gpsIsFresh = old?.provider == LocationManager.GPS_PROVIDER && new.elapsedRealtimeNanos - old.elapsedRealtimeNanos < GPS_PRIORITY_NS
        if (new.provider == LocationManager.GPS_PROVIDER || !gpsIsFresh) last = new
    }

    private companion object {
        const val INTERVAL_MS = 1_000L
        const val GPS_PRIORITY_NS = 30_000_000_000L
    }
}

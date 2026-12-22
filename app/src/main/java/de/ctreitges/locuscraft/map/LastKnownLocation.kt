package de.ctreitges.locuscraft.map

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationManager

/**
 * Zuletzt bekannte Position des Geräts, die jüngere von GPS und Netzwerk; null ohne Position, ohne Erlaubnis oder ohne
 * diese Anbieter. Sie kann Stunden alt sein: nur für Pfeil und Startansicht, nicht fürs Folgen.
 */
fun LocationManager.newestLastKnownLocation(): Location? =
    listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .mapNotNull(::lastKnownOrNull)
        .maxByOrNull { it.elapsedRealtimeNanos }

@SuppressLint("MissingPermission") // ohne Erlaubnis: SecurityException → keine Position
private fun LocationManager.lastKnownOrNull(provider: String): Location? = try {
    getLastKnownLocation(provider)
} catch (e: IllegalArgumentException) { // Gerät ohne diesen Anbieter
    null
} catch (e: SecurityException) {
    null
}

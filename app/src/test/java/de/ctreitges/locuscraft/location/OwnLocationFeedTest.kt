package de.ctreitges.locuscraft.location

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Position ohne geladene Karte: ohne sie stünde auf der Notfall-Seite für immer „Suche GPS-Signal“. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class OwnLocationFeedTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val feed = OwnLocationFeed(manager)

    private fun arrives(provider: String, lat: Double, seconds: Long) {
        shadowOf(manager).simulateLocation(
            Location(provider).apply {
                latitude = lat
                longitude = 6.95
                accuracy = 8f
                time = seconds * 1_000
                elapsedRealtimeNanos = seconds * 1_000_000_000
            },
        )
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun measuresWithoutAMapAndPrefersGps() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(manager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        shadowOf(manager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        feed.start()
        assertNull(feed.fix)
        arrives(LocationManager.NETWORK_PROVIDER, 50.1, 100)
        assertEquals(50.1, feed.fix!!.point.lat, 0.0)
        arrives(LocationManager.GPS_PROVIDER, 50.2, 105)
        arrives(LocationManager.NETWORK_PROVIDER, 50.3, 110)
        assertEquals("GPS geht vor", 50.2, feed.fix!!.point.lat, 0.0)
        assertEquals(8f, feed.fix!!.accuracyM)
        arrives(LocationManager.NETWORK_PROVIDER, 50.4, 140)
        assertEquals("nach 30 s ohne GPS", 50.4, feed.fix!!.point.lat, 0.0)
        feed.stop()
        arrives(LocationManager.GPS_PROVIDER, 50.5, 150)
        assertEquals("nach dem Schließen", 50.4, feed.fix!!.point.lat, 0.0)
    }
}

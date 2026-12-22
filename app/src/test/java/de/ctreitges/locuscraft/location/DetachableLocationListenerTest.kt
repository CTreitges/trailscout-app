package de.ctreitges.locuscraft.location

import android.location.Location
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Teil 5: Zuhörer, den LocationManager nach removeUpdates noch festhält, darf sein Ziel nicht mehr erreichen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class DetachableLocationListenerTest {
    @Test
    fun passesPositionsUntilDetached() {
        val got = mutableListOf<Location>()
        val listener = DetachableLocationListener { got += it }
        val fix = Location("gps")
        listener.onLocationChanged(fix)
        listener.detach()
        listener.onLocationChanged(fix)
        assertEquals(1, got.size)
    }
}

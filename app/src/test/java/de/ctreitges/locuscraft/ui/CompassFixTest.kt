package de.ctreitges.locuscraft.ui

import android.location.Location
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.recording.GpsSample
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * Höhe auf Kompass und großer Anzeige (Audit A16): `altitude` ist die Höhe über dem WGS84-Ellipsoid, in Deutschland rund
 * 47 m über der Meereshöhe. Gezeigt wird nur die Meereshöhe, sonst „–“.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CompassFixTest {
    private fun location(ellipsoid: Double?, msl: Double?) = Location("gps").apply {
        latitude = 50.33
        longitude = 6.95
        ellipsoid?.let { altitude = it }
        msl?.let { mslAltitudeMeters = it }
    }

    private fun shownHeight(location: Location) = CompassFix.of(location, speedMps = null).altitudeM

    @Test
    fun heightIsTheOneOnTheSummitSign() {
        assertEquals(500.0, shownHeight(location(ellipsoid = 547.0, msl = 500.0))!!, 0.0)
    }

    @Test
    fun ellipsoidHeightAloneIsNotShown() {
        assertNull(shownHeight(location(ellipsoid = 547.0, msl = null)))
    }

    @Test
    fun missingSeaLevelIsAddedToACopy() = runBlocking {
        val original = location(ellipsoid = 547.0, msl = null)
        val converted = GpsSample.withSeaLevel(original) { it.mslAltitudeMeters = it.altitude - 47.0 }
        assertEquals(500.0, shownHeight(converted)!!, 0.0)
        assertFalse("Die Karte behält ihren Standort unverändert", original.hasMslAltitude())
    }

    @Test
    fun failedConversionShowsNoHeight() = runBlocking {
        assertNull(shownHeight(GpsSample.withSeaLevel(location(547.0, null)) { throw IOException("Geoid-Daten nicht lesbar") }))
    }

    @Test
    fun nothingIsConvertedWhenNotNeeded() = runBlocking {
        for (location in listOf(location(547.0, 500.0), location(null, null))) {
            assertSame(location, GpsSample.withSeaLevel(location) { error("nicht nötig") })
        }
    }
}

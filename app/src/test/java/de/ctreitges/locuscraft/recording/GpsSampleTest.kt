package de.ctreitges.locuscraft.recording

import android.location.Location
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * Höhe der Aufzeichnung (Review PR #27): Android liefert in `altitude` die Höhe über dem WGS84-Ellipsoid, in
 * Deutschland rund 47 m über der Meereshöhe. Gespeichert wird nur die Meereshöhe (`mslAltitudeMeters`, notfalls per
 * AltitudeConverter ergänzt); ohne sie lieber keine Höhe als eine um ~47 m falsche oder ein Sprung im Profil.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class GpsSampleTest {
    private fun location(ellipsoid: Double?, msl: Double?) = Location("gps").apply {
        latitude = 50.33
        longitude = 6.95
        time = 1_000
        accuracy = 4f
        ellipsoid?.let { altitude = it }
        msl?.let { mslAltitudeMeters = it }
    }

    @Test
    fun seaLevelHeightIsStored() {
        assertEquals(700.0, GpsSample.of(location(ellipsoid = 747.0, msl = 700.0)).altitudeM!!, 0.0)
    }

    @Test
    fun ellipsoidHeightAloneIsNotStored() {
        // Vorher: 747 m gespeichert (Gipfel 700 m) — Höchster Punkt im Profil 47 m zu hoch.
        assertNull(GpsSample.of(location(ellipsoid = 747.0, msl = null)).altitudeM)
    }

    @Test
    fun noHeightStaysWithoutHeight() {
        assertNull(GpsSample.of(location(ellipsoid = null, msl = null)).altitudeM)
    }

    @Test
    fun converterAddsSeaLevelWhenMissing() {
        val loc = location(ellipsoid = 747.0, msl = null)
        GpsSample.addSeaLevel(loc) { it.mslAltitudeMeters = it.altitude - 47.0 }
        assertEquals(700.0, GpsSample.of(loc).altitudeM!!, 0.0)
    }

    @Test
    fun converterErrorLeavesNoHeight() {
        val loc = location(ellipsoid = 747.0, msl = null)
        GpsSample.addSeaLevel(loc) { throw IOException("Geoid-Daten nicht lesbar") }
        assertNull(GpsSample.of(loc).altitudeM)
    }

    @Test
    fun converterIsNotCalledWhenNotNeeded() {
        var calls = 0
        GpsSample.addSeaLevel(location(ellipsoid = 747.0, msl = 700.0)) { calls++ }
        GpsSample.addSeaLevel(location(ellipsoid = null, msl = null)) { calls++ }
        assertEquals(0, calls)
    }
}

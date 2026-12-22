package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.weather.ApproxPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Welche Gegend die Wetterseite nimmt und wann sie „hier“ heißen darf (W5). */
class WeatherSpotTest {
    private val here = ApproxPlace(504, 69)
    private val map = ApproxPlace(520, 100)

    private fun source(ageMs: Long?, approximate: Boolean = false) = WeatherSpot.of(here, ageMs, approximate, map)?.source

    @Test
    fun freshLocationIsHere() {
        assertEquals(WeatherSpot(here, SpotSource.LOCATION), WeatherSpot.of(here, 0, false, map))
        assertEquals(SpotSource.LOCATION, source(120_000))
    }

    @Test
    fun oldLocationKeepsItsPlaceButIsNotHere() {
        assertEquals(WeatherSpot(here, SpotSource.OLD_LOCATION), WeatherSpot.of(here, 120_001, false, map))
        assertEquals(SpotSource.OLD_LOCATION, source(40 * 60_000L))
    }

    @Test
    fun approximateLocationMayBeOlder() {
        assertEquals(SpotSource.LOCATION, source(15 * 60_000L, approximate = true))
        assertEquals(SpotSource.OLD_LOCATION, source(15 * 60_000L + 1, approximate = true))
    }

    @Test
    fun unknownOrNegativeAgeIsOld() {
        assertEquals(SpotSource.OLD_LOCATION, source(null))
        assertEquals(SpotSource.OLD_LOCATION, source(-1))
    }

    /** Dieselbe Regel für „In der Nähe“ und den Start einer Route. */
    @Test
    fun theSharedRuleHasTheSameLimits() {
        assertEquals(false, WeatherSpot.isOld(120_000, approximate = false))
        assertEquals(true, WeatherSpot.isOld(120_001, approximate = false))
        assertEquals(false, WeatherSpot.isOld(15 * 60_000L, approximate = true))
        assertEquals(true, WeatherSpot.isOld(null, approximate = false))
        assertEquals(true, WeatherSpot.isOld(-1, approximate = false))
    }

    @Test
    fun mapCenterOnlyWithoutLocationAndNamedAsSuch() {
        assertEquals(WeatherSpot(map, SpotSource.MAP), WeatherSpot.of(null, null, false, map))
        assertNull(WeatherSpot.of(null, null, false, null))
    }
}

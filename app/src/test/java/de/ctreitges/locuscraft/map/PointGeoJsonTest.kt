package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.library.PointEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class PointGeoJsonTest {
    @Test
    fun featureWithIdNameSymbolLonLat() {
        val p = PointEntity(id = 5, name = "Hütte", lat = 50.1, lon = 6.9, symbol = "HOUSE", createdAtMillis = 0)
        assertEquals(
            """{"type":"FeatureCollection","features":[{"type":"Feature","properties":{"id":5,"name":"Hütte","symbol":"HOUSE"},""" +
                """"geometry":{"type":"Point","coordinates":[6.9000000,50.1000000]}}]}""",
            PointGeoJson.collection(listOf(p)),
        )
    }

    @Test
    fun unknownSymbolIsWrittenAsPin() {
        val p = PointEntity(id = 1, name = "x", lat = 0.0, lon = 0.0, symbol = "???", createdAtMillis = 0)
        assertEquals(true, PointGeoJson.collection(listOf(p)).contains(""""symbol":"PIN""""))
    }

    @Test
    fun namesAreEscaped() {
        assertEquals(""""Sag \"Hallo\" \\ zwei\u000aZeilen\u0009Tab"""",PointGeoJson.quote("Sag \"Hallo\" \\ zwei\nZeilen\tTab"))
    }

    @Test
    fun noPointsGiveEmptyCollection() {
        assertEquals("""{"type":"FeatureCollection","features":[]}""", PointGeoJson.collection(emptyList()))
    }
}

package de.ctreitges.locuscraft.recording

import de.ctreitges.locuscraft.library.TrackPointEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackGeoJsonTest {
    private fun p(lat: Double, lon: Double, segment: Int) =
        TrackPointEntity(trackId = 1, lat = lat, lon = lon, timeMillis = 0, altitudeM = null, segment = segment)

    @Test
    fun oneLinePerSegmentLonLatSinglePointsDropped() {
        val json = TrackGeoJson.multiLine(
            listOf(p(50.0, 7.0, 0), p(50.1, 7.1, 0), p(50.2, 7.2, 1), p(50.3, 7.3, 2), p(50.4, 7.4, 2)),
        )
        assertEquals(
            """{"type":"Feature","properties":{},"geometry":{"type":"MultiLineString","coordinates":""" +
                """[[[7.0000000,50.0000000],[7.1000000,50.1000000]],[[7.3000000,50.3000000],[7.4000000,50.4000000]]]}}""",
            json,
        )
    }

    @Test
    fun savedTracksOneFeatureEach() {
        val json = TrackGeoJson.collection(listOf(listOf(p(50.0, 7.0, 0), p(50.1, 7.1, 0)), listOf(p(51.0, 8.0, 0), p(51.1, 8.1, 0))))
        assertEquals(
            """{"type":"FeatureCollection","features":[""" +
                """{"type":"Feature","properties":{},"geometry":{"type":"MultiLineString","coordinates":[[[7.0000000,50.0000000],[7.1000000,50.1000000]]]}},""" +
                """{"type":"Feature","properties":{},"geometry":{"type":"MultiLineString","coordinates":[[[8.0000000,51.0000000],[8.1000000,51.1000000]]]}}]}""",
            json,
        )
        assertEquals("""{"type":"FeatureCollection","features":[]}""", TrackGeoJson.collection(emptyList()))
    }

    @Test
    fun noPointsGiveEmptyLine() {
        assertEquals(
            """{"type":"Feature","properties":{},"geometry":{"type":"MultiLineString","coordinates":[]}}""",
            TrackGeoJson.multiLine(emptyList()),
        )
    }
}

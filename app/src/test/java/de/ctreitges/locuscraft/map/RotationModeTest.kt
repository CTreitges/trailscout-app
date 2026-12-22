package de.ctreitges.locuscraft.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Drehmodi (M3b R2 „Modi“): Knopf reihum, Nadel, Zwei-Finger-Drehung, Kamera nur beim Folgen, Speichern. */
class RotationModeTest {
    @Test
    fun buttonCyclesNorthCourseCompass() {
        assertEquals(RotationMode.COURSE_UP, MapRotation.next(RotationMode.NORTH_UP))
        assertEquals(RotationMode.COMPASS, MapRotation.next(RotationMode.COURSE_UP))
        assertEquals(RotationMode.NORTH_UP, MapRotation.next(RotationMode.COMPASS))
    }

    @Test
    fun buttonBringsFreeRotationBackToNorth() {
        assertEquals(RotationMode.NORTH_UP, MapRotation.next(RotationMode.FREE))
    }

    @Test
    fun needleAlwaysTurnsNorthUp() {
        assertEquals(RotationMode.NORTH_UP, MapRotation.onNeedle())
    }

    @Test
    fun twoFingerRotationLeavesTheMapAsTurned() {
        assertEquals(RotationMode.FREE, MapRotation.onRotateGesture())
        assertFalse(MapRotation.isAuto(RotationMode.FREE))
    }

    @Test
    fun onlyCourseAndCompassTurnByThemselves() {
        assertTrue(MapRotation.isAuto(RotationMode.COURSE_UP))
        assertTrue(MapRotation.isAuto(RotationMode.COMPASS))
        assertFalse(MapRotation.isAuto(RotationMode.NORTH_UP))
    }

    @Test
    fun mapTurnsByItselfOnlyWhileFollowing() {
        RotationMode.entries.forEach { assertEquals(FollowCamera.NONE, MapRotation.camera(it, following = false)) }
        assertEquals(FollowCamera.POSITION, MapRotation.camera(RotationMode.NORTH_UP, following = true))
        assertEquals(FollowCamera.POSITION, MapRotation.camera(RotationMode.FREE, following = true))
        assertEquals(FollowCamera.POSITION_AND_HEADING, MapRotation.camera(RotationMode.COURSE_UP, following = true))
        assertEquals(FollowCamera.POSITION_AND_HEADING, MapRotation.camera(RotationMode.COMPASS, following = true))
    }

    @Test
    fun courseModeTakesGpsCourseOthersTheSensor() {
        assertEquals(HeadingSource.COURSE, MapRotation.headingSource(RotationMode.COURSE_UP, courseFeed = true))
        assertEquals(HeadingSource.SENSOR, MapRotation.headingSource(RotationMode.COMPASS, courseFeed = true))
        assertEquals(HeadingSource.SENSOR, MapRotation.headingSource(RotationMode.NORTH_UP, courseFeed = false))
        assertEquals(HeadingSource.SENSOR, MapRotation.headingSource(RotationMode.FREE, courseFeed = false))
    }

    @Test
    fun courseModeWithoutGpsPositionsFallsBackToCompass() {
        // nur „ungefähr“ erlaubt, kein GPS-Anbieter oder App im Hintergrund (Review PR #28)
        assertEquals(HeadingSource.SENSOR, MapRotation.headingSource(RotationMode.COURSE_UP, courseFeed = false))
    }

    @Test
    fun recreatedActivityKeepsFreeRotationOverStoredMode() {
        // Review PR #28: die MapView stellt die gedrehte Kamera wieder her, der Knopf muss „frei gedreht“ zeigen.
        assertEquals(RotationMode.FREE, MapRotation.restore("FREE", "COURSE_UP"))
        assertEquals(RotationMode.COMPASS, MapRotation.restore("COMPASS", "NORTH_UP"))
        assertEquals(RotationMode.COURSE_UP, MapRotation.restore(null, "COURSE_UP"))
        assertEquals(RotationMode.NORTH_UP, MapRotation.restore("Unsinn", "FREE"))
    }

    @Test
    fun onlyNorthUpResetsTheBearing() {
        assertEquals(0.0, MapRotation.bearingOnSwitch(RotationMode.NORTH_UP)!!, 0.0)
        assertNull(MapRotation.bearingOnSwitch(RotationMode.FREE))
        assertNull(MapRotation.bearingOnSwitch(RotationMode.COURSE_UP))
        assertNull(MapRotation.bearingOnSwitch(RotationMode.COMPASS))
    }

    @Test
    fun savedModeSurvivesRestartButFreeAndUnknownStartNorth() {
        assertEquals(RotationMode.COURSE_UP, MapRotation.restore("COURSE_UP"))
        assertEquals(RotationMode.COMPASS, MapRotation.restore("COMPASS"))
        assertEquals(RotationMode.NORTH_UP, MapRotation.restore("FREE"))
        assertEquals(RotationMode.NORTH_UP, MapRotation.restore(null))
        assertEquals(RotationMode.NORTH_UP, MapRotation.restore("SOUTH_UP"))
    }
}

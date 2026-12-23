package de.ctreitges.locuscraft.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationStateTest {
    private val second = 1_000_000_000L

    @Test
    fun accessPrefersPrecise() {
        assertEquals(LocationAccess.PRECISE, LocationState.access(fine = true, coarse = true))
        assertEquals(LocationAccess.APPROXIMATE, LocationState.access(fine = false, coarse = true))
        assertEquals(LocationAccess.NONE, LocationState.access(fine = false, coarse = false))
    }

    @Test
    fun noFixWithoutLocation() {
        assertEquals(FixState.NONE, LocationState.fix(null, 100 * second))
    }

    @Test
    fun fixIsFreshUpToTheLimitAndStaleAfter() {
        val now = 1_000 * second
        assertEquals(FixState.FRESH, LocationState.fix(now, now))
        assertEquals(FixState.FRESH, LocationState.fix(now - 30 * second, now))
        assertEquals(FixState.STALE, LocationState.fix(now - 31 * second, now))
    }

    @Test
    fun fixFromTheFutureCountsAsFresh() {
        // Uhren von Provider und System können leicht versetzt sein; negatives Alter darf nicht „veraltet“ heißen.
        assertEquals(FixState.FRESH, LocationState.fix(10 * second, 9 * second))
    }

    @Test
    fun approximatePositionStaysFreshLonger() {
        val now = 10_000 * second
        val staleAfter = LocationState.staleAfterMs(LocationAccess.APPROXIMATE)
        assertEquals(FixState.FRESH, LocationState.fix(now - 10 * 60 * second, now, staleAfter))
        assertEquals(FixState.STALE, LocationState.fix(now - 16 * 60 * second, now, staleAfter))
        assertEquals(LocationState.STALE_AFTER_MS, LocationState.staleAfterMs(LocationAccess.PRECISE))
    }

    @Test
    fun pointHereIsNotSavedSilentlyAbove50Metres() {
        fun answer(accuracyM: Float?) = LocationState.pointHere(LocationAccess.PRECISE, FixState.FRESH, locationOn = true, accuracyM)
        assertEquals(PointHere.SAVE, answer(50f))
        assertEquals(PointHere.TOO_INEXACT, answer(50.1f))
        assertEquals("ohne Angabe wie bisher", PointHere.SAVE, answer(null))
        // Eine alte Stelle bleibt „kein Standort“: „Trotzdem speichern“ gäbe es dafür nicht.
        assertEquals(PointHere.NO_FIX, LocationState.pointHere(LocationAccess.PRECISE, FixState.STALE, locationOn = true, 80f))
    }

    @Test
    fun saveAnywayHoldsUpToOneAndAHalfTimesTheNamedAccuracy() {
        assertTrue("besser", LocationState.stillAgreed(80f, 60f))
        assertTrue("genau das Anderthalbfache", LocationState.stillAgreed(80f, 120f))
        assertFalse("darüber", LocationState.stillAgreed(80f, 120.1f))
        assertFalse("nichts genannt", LocationState.stillAgreed(null, 80f))
    }

    @Test
    fun bannerExplainsBeforeFirstRequest() {
        assertEquals(LocationBanner.EXPLAIN, LocationState.banner(LocationAccess.NONE, askedBefore = false, dismissed = false))
    }

    @Test
    fun bannerShowsDeniedAfterRefusalUntilDismissed() {
        assertEquals(LocationBanner.DENIED, LocationState.banner(LocationAccess.NONE, askedBefore = true, dismissed = false))
        assertEquals(LocationBanner.NONE, LocationState.banner(LocationAccess.NONE, askedBefore = true, dismissed = true))
    }

    @Test
    fun noBannerWithAnyAccess() {
        for (access in listOf(LocationAccess.PRECISE, LocationAccess.APPROXIMATE)) {
            assertEquals(LocationBanner.NONE, LocationState.banner(access, askedBefore = true, dismissed = false))
            assertEquals(LocationBanner.NONE, LocationState.banner(access, askedBefore = false, dismissed = false))
        }
    }

    @Test
    fun statusSearchingOnlyWithMapAndPreciseAccess() {
        assertEquals(LocationStatus.SEARCHING, LocationState.status(LocationAccess.PRECISE, FixState.NONE, hasMap = true))
        assertEquals(LocationStatus.SEARCHING, LocationState.status(LocationAccess.PRECISE, FixState.STALE, hasMap = true))
        assertEquals(LocationStatus.NONE, LocationState.status(LocationAccess.PRECISE, FixState.FRESH, hasMap = true))
    }

    @Test
    fun statusNoneWithoutMapOrAccess() {
        assertEquals(LocationStatus.NONE, LocationState.status(LocationAccess.PRECISE, FixState.NONE, hasMap = false))
        assertEquals(LocationStatus.NONE, LocationState.status(LocationAccess.NONE, FixState.NONE, hasMap = true))
    }

    @Test
    fun statusApproximateWinsOverSearching() {
        assertEquals(LocationStatus.APPROXIMATE, LocationState.status(LocationAccess.APPROXIMATE, FixState.STALE, hasMap = true))
        assertEquals(LocationStatus.APPROXIMATE, LocationState.status(LocationAccess.APPROXIMATE, FixState.FRESH, hasMap = true))
    }

    /** Befund S5: bei ausgeschaltetem Standort stand endlos „Suche GPS-Signal …“ da. */
    @Test
    fun locationSwitchedOffIsNamedInsteadOfSearching() {
        for (access in listOf(LocationAccess.PRECISE, LocationAccess.APPROXIMATE)) {
            for (fix in FixState.entries) {
                assertEquals(LocationStatus.OFF, LocationState.status(access, fix, hasMap = true, locationOn = false))
            }
        }
        // Ohne Erlaubnis zuerst die Erlaubnis: der Schalter allein hilft nicht.
        assertEquals(LocationStatus.NONE, LocationState.status(LocationAccess.NONE, FixState.NONE, hasMap = true, locationOn = false))
    }

    @Test
    fun locationSwitchedOffShowsABannerUntilDismissed() {
        val precise = LocationAccess.PRECISE
        assertEquals(LocationBanner.OFF, LocationState.banner(precise, askedBefore = true, dismissed = false, locationOn = false))
        assertEquals(LocationBanner.NONE, LocationState.banner(precise, askedBefore = true, dismissed = true, locationOn = false))
        assertEquals(LocationBanner.NONE, LocationState.banner(precise, askedBefore = true, dismissed = false, locationOn = true))
        assertEquals(LocationBanner.DENIED, LocationState.banner(LocationAccess.NONE, askedBefore = true, dismissed = false, locationOn = false))
    }

    @Test
    fun followZoomOnlyWhenZoomedOut() {
        assertEquals(LocationState.FOLLOW_ZOOM, LocationState.followZoom(9.0)!!, 0.0)
        assertNull(LocationState.followZoom(13.0))
        assertNull(LocationState.followZoom(17.0))
    }

    /**
     * Regression: nach Prozessende bzw. Kaltstart (N6) blieb die Karte in der Weltansicht, obwohl „Folgt“ aktiv war —
     * ohne Position muss der Zoom sofort an der Kamera gesetzt werden, auch wenn schon gefolgt wird.
     */
    @Test
    fun followStartZoomsNowWithoutFix() {
        assertEquals(FollowStart.ZOOM_NOW, LocationState.followStart(alreadyTracking = false, hasFix = false))
        assertEquals(FollowStart.ZOOM_NOW, LocationState.followStart(alreadyTracking = true, hasFix = false))
        assertEquals(FollowStart.ZOOM_WHILE_TRACKING, LocationState.followStart(alreadyTracking = true, hasFix = true))
        assertEquals(FollowStart.TRANSITION, LocationState.followStart(alreadyTracking = false, hasFix = true))
    }
}

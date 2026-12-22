package de.ctreitges.locuscraft.map.mapsforge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Welche Geste das Folgen beendet (Mapsforge Teil 4): nur das Verschieben mit einem Finger. Mapsforge meldet bei
 * jedem Zoom zuerst auch ein Verschieben — das darf das Folgen nicht beenden.
 */
class GestureTest {
    @Test
    fun oneFingerDragIsAPan() {
        assertTrue(isPan(moved = true, zoomed = false, pointers = 1, secondFinger = false))
    }

    @Test
    fun pinchZoomIsNoPan() {
        assertFalse(isPan(moved = true, zoomed = true, pointers = 2, secondFinger = false))
    }

    @Test
    fun doubleTapZoomIsNoPan() {
        assertFalse(isPan(moved = true, zoomed = true, pointers = 1, secondFinger = false))
    }

    @Test
    fun touchWithoutMoveIsNoPan() {
        assertFalse(isPan(moved = false, zoomed = false, pointers = 1, secondFinger = false))
        assertFalse(isPan(moved = false, zoomed = true, pointers = 1, secondFinger = false))
    }

    /**
     * /code-review PR #42: Zwei Finger kurz aufgelegt, ohne zu zoomen oder zu drehen — beim Abheben verschiebt der
     * letzte Finger die Karte um wenige Bildpunkte (Mapsforge meldet das ab 1 px). Das beendet das Folgen nicht.
     */
    @Test
    fun lastFingerOfATwoFingerTouchIsNoPan() {
        assertFalse(isPan(moved = true, zoomed = false, pointers = 1, secondFinger = true))
    }

    @Test
    fun moveReportedWithTwoFingersIsNoPan() {
        assertFalse(isPan(moved = true, zoomed = false, pointers = 2, secondFinger = false))
    }
}

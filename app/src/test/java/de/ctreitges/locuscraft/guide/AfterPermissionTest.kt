package de.ctreitges.locuscraft.guide

import de.ctreitges.locuscraft.location.LocationAccess
import org.junit.Assert.assertEquals
import org.junit.Test

/** Antwort im Erlaubnis-Dialog beim Navigationsstart (Todo 01a23666-b7ce; Drehen: [GuidanceRotationTest]). */
class AfterPermissionTest {
    @Test
    fun preciseWithWaitingTargetStartsGuidance() {
        assertEquals(AfterPermission.BEGIN, afterPermission(LocationAccess.PRECISE, hasTarget = true))
    }

    @Test
    fun preciseWithoutTargetAsksToTapAgain() {
        // Hat Android die App während des Dialogs beendet, fehlt das Ziel: nicht still nichts tun.
        assertEquals(AfterPermission.TAP_AGAIN, afterPermission(LocationAccess.PRECISE, hasTarget = false))
    }

    @Test
    fun approximateOrDeniedDoNotDependOnTarget() {
        for (hasTarget in listOf(true, false)) {
            assertEquals(AfterPermission.NEEDS_PRECISE, afterPermission(LocationAccess.APPROXIMATE, hasTarget))
            assertEquals(AfterPermission.DENIED, afterPermission(LocationAccess.NONE, hasTarget))
        }
    }
}

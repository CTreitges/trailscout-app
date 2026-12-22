package de.ctreitges.locuscraft.recording

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Anstoßen des Dienstes gescheitert: „steht“ nur, wenn wirklich niemand aufzeichnet (Prüfer TF-RIDE). */
class RecordingHubTest {
    @After
    fun cleanup() {
        RecordingHub.serviceActive = false
        RecordingHub.clear()
    }

    @Test
    fun runningServiceKeepsItsOwnReport() {
        val own = RecordingStatus(RecordingProblem.LOCATION_OFF, RecordingGap(1, 2))
        RecordingHub.serviceActive = true
        RecordingHub.publish(own)
        RecordingHub.resumeFailed()
        assertEquals(own, RecordingHub.status.value)
    }

    @Test
    fun withoutServiceTheRecordingStands() {
        RecordingHub.resumeFailed()
        assertEquals(RecordingStatus(RecordingProblem.INTERRUPTED), RecordingHub.status.value)
    }
}

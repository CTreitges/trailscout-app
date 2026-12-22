package de.ctreitges.locuscraft.io

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.ui.ImportState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Review Teil 5: nach Neuaufbau (Schriftgröße, Prozessende) nie wieder die Vorschau, wenn schon übernommen wurde. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ImportStateTest {
    private fun roundTrip(state: ImportState): ImportState? =
        ImportActivity.restoredState(Bundle().also { ImportActivity.saveState(state, it) })

    @Test
    fun doneStaysDone() {
        val done = ImportState.Done(ImportCounts(tracks = 2, trackPoints = 120, points = 5), "Eifel")
        assertEquals(done, roundTrip(done))
    }

    @Test
    fun importingBecomesInterruptedNotPreview() {
        assertEquals(ImportState.Interrupted, roundTrip(ImportState.Importing))
    }

    @Test
    fun previewAndErrorsAreReadAgain() {
        val doc = GeoDocument(null, emptyList(), listOf(GeoWaypoint("P", 1.0, 2.0)))
        assertNull(roundTrip(ImportState.Preview(doc, GeoFormat.GPX, "a.gpx", "a")))
        assertNull(roundTrip(ImportState.Reading))
        assertNull(roundTrip(ImportState.Failed(GeoError.EMPTY)))
    }
}

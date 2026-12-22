package de.ctreitges.locuscraft.map.mapsforge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException

/** Kartenstil nicht geladen: Der Nutzer liest, was los ist und was er tun kann. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class StyleErrorTextTest {
    private fun text(cause: Throwable) =
        ApplicationProvider.getApplicationContext<Context>().getString(MapsforgeEngine.styleErrorText(cause))

    @Test
    fun memoryAndBrokenFileGetDifferentAdvice() {
        assertTrue("Schließe andere Apps." in text(OutOfMemoryError()))
        assertTrue("Füge Elevate" in text(IOException("kaputt")))
    }
}

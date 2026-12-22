package de.ctreitges.locuscraft.recording

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Review-Befund 3: Tippen auf die Aufzeichnungs-Benachrichtigung, während der Import-Bildschirm über der Karte lag,
 * öffnete eine zweite Karte (SINGLE_TOP greift nur, wenn die Karte ganz oben liegt). Erwartet: dieselbe Karte nach vorn,
 * Bildschirme darüber schließen — wie „Zur Karte“ nach einem Import. Container-Beleg: progress.md (R3 activities).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NotificationTapTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun tapBringsTheExistingMapToFront() {
        val intent = RecordingNotification.openAppIntent(context)
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        val needed = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        assertEquals(needed, intent.flags and needed)
    }
}

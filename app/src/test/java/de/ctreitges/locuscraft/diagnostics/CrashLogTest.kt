package de.ctreitges.locuscraft.diagnostics

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder
import java.io.File

/** Absturzspur mit Android: einmal melden, danach nur noch auf Wunsch ansehen (V18). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CrashLogTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val before = Thread.getDefaultUncaughtExceptionHandler()
    private val log = CrashLog(app)

    @Before
    fun freshInstall() {
        app.getSharedPreferences(CrashLog.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        File(app.filesDir, CrashLog.FILE).delete()
    }

    @After
    fun cleanup() = Thread.setDefaultUncaughtExceptionHandler(before)

    private fun crash(atMillis: Long) = shadowOf(app.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(
        ApplicationExitInfoBuilder.newBuilder()
            .setProcessName(app.packageName)
            .setReason(ApplicationExitInfo.REASON_CRASH)
            .setTimestamp(atMillis)
            .build(),
    )

    @Test
    fun newCrashIsReportedUntilSeenAndStaysReadable() {
        log.install()
        assertFalse(log.hasUnseen())
        assertNull(log.report())

        // Kurz nach der Einrichtung: Die Uhr im Test steht nicht, darum mit Abstand.
        crash(System.currentTimeMillis() + 1)
        Thread.sleep(5)
        assertTrue(log.hasUnseen())
        log.markSeen()
        assertFalse(CrashLog(app).hasUnseen())
        assertTrue(CrashLog(app).report()!!.contains("CRASH"))
    }

    @Test
    fun crashesOfAnOlderVersionAreNotAnnounced() {
        crash(System.currentTimeMillis() - 60_000)
        log.install()
        assertFalse(log.hasUnseen())
    }

    @Test
    fun handlerIsInstalledOnlyOnce() {
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> }
        log.install()
        val first = Thread.getDefaultUncaughtExceptionHandler()
        CrashLog(app).install()
        assertTrue(first is CrashHandler)
        assertSame(first, Thread.getDefaultUncaughtExceptionHandler())
    }
}

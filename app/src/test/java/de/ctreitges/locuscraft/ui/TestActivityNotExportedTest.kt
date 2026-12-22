package de.ctreitges.locuscraft.ui

import android.content.ComponentName
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Review PR #12: ui-test-manifest legt für die Oberflächen-Tests eine leere ComponentActivity in die Debug-APK — die
 * APK, die aufs Handy kommt. Sie darf von anderen Apps nicht startbar sein. Dasselbe gilt für die PreviewActivity aus
 * ui-tooling (TS-SEC-03).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class TestActivityNotExportedTest {
    @Test
    fun emptyTestActivityIsNotExported() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getActivityInfo(ComponentName(context, "androidx.activity.ComponentActivity"), 0)
        assertFalse(info.exported)
    }

    @Test
    fun composePreviewActivityIsNotExported() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getActivityInfo(ComponentName(context, "androidx.compose.ui.tooling.PreviewActivity"), 0)
        assertFalse(info.exported)
    }
}

package de.ctreitges.locuscraft.diagnostics

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Der Nutzer sieht genau den Text, der geteilt wird, und ohne Tippen geht nichts hinaus. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CrashDialogTest {
    @get:Rule
    val rule = createComposeRule()

    private val called = mutableListOf<String>()
    private val report = "TrailScout 1\nCRASH\n  at Foo.bar(Foo.kt:7)"

    private fun tap(text: String) = rule.onNode(hasText(text) and hasClickAction()).performClick()

    @Test
    fun noticeOffersToLookOrToLeaveIt() {
        rule.show(2f) { CrashNoticeDialog({ called += "ansehen" }, { called += "später" }) }
        rule.onNodeWithText("nur verschickt, wenn du ihn teilst", substring = true).assertExists()
        tap("Bericht ansehen")
        tap("Nicht jetzt")
        assertEquals(listOf("ansehen", "später"), called)
    }

    @Test
    fun wholeReportIsShownBeforeSharing() {
        rule.show(1f) { CrashReportDialog(report, { called += "teilen" }, { called += "schließen" }) }
        rule.onNodeWithText(report).assertExists()
        assertEquals(emptyList<String>(), called)
        tap("Schließen")
        tap("Teilen")
        assertEquals(listOf("schließen", "teilen"), called)
    }

    @Test
    @Suppress("DEPRECATION")
    fun shareCarriesExactlyTheShownText() {
        val chooser = CrashLog.shareIntent(ApplicationProvider.getApplicationContext<Context>(), report)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(report, send.getStringExtra(Intent.EXTRA_TEXT))
        assertFalse(send.hasExtra(Intent.EXTRA_STREAM))
    }
}

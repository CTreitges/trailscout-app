package de.ctreitges.locuscraft.ui.components

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Rückfrage: Frage als Überschrift, Knopf nennt die Tat, beide Knöpfe groß genug (Audit M4). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TsConfirmDialogTest {
    @get:Rule
    val rule = createComposeRule()

    private fun check(fontScale: Float) {
        val events = mutableListOf<String>()
        rule.show(fontScale) {
            TsConfirmDialog(
                title = "Aufzeichnung verwerfen?",
                text = "Alle Punkte dieser Aufzeichnung werden gelöscht.",
                confirmLabel = "Verwerfen",
                onConfirm = { events += "verwerfen" },
                onDismiss = { events += "abbrechen" },
                destructive = true,
            )
        }
        rule.onNodeWithText("Aufzeichnung verwerfen?").assert(isHeading).assertIsDisplayed()
        rule.onNodeWithText("Alle Punkte dieser Aufzeichnung werden gelöscht.").assertIsDisplayed()
        listOf("Verwerfen", "Abbrechen").forEach {
            rule.onNodeWithText(it).assertHeightIsAtLeast(48.dp)
            rule.onNodeWithText(it, useUnmergedTree = true).assertFullyReadable()
            rule.onNodeWithText(it).performClick()
        }
        assertEquals(listOf("verwerfen", "abbrechen"), events)
    }

    @Test
    fun namedButtonConfirms() = check(1f)

    @Test
    fun dialogStaysReadableAtDoubleFont() = check(2f)
}

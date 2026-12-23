package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.ui.components.LocalHelp
import de.ctreitges.locuscraft.ui.components.assertFullyReadable
import de.ctreitges.locuscraft.ui.theme.TrailScoutTheme
import org.junit.Assert.assertTrue

/**
 * Ein Dialog der App. [buttons] melden ihre Beschriftung an `done`, [closing] schließen nur. [open] ist der Knopf auf dem Bildschirm
 * dahinter, der den Dialog erst öffnet.
 */
internal class DialogCase(
    val name: String,
    val buttons: List<String>,
    val closing: List<String> = emptyList(),
    val open: String? = null,
    val content: @Composable (done: (String) -> Unit) -> Unit,
)

/**
 * Jeder Knopf jedes Dialogs ist da, nach dem Rollen ganz zu sehen und lesbar, und er wirkt; kein Text ist abgeschnitten. Fenstergröße und Schrift kommen aus
 * `@Config`: Ein Dialog ist ein eigenes Fenster und übernimmt eine Schriftgröße aus `LocalDensity` nicht.
 */
internal fun ComposeContentTestRule.assertEveryButtonWorks(cases: List<DialogCase>) {
    val helpLabel = ApplicationProvider.getApplicationContext<Context>().getString(R.string.view_help)
    val help = ScreenBench.newHelp()
    var shown by mutableStateOf<DialogCase?>(null)
    var round by mutableIntStateOf(0)
    val done = mutableListOf<String>()
    setContent {
        CompositionLocalProvider(LocalHelp provides help) {
            TrailScoutTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) { key(round) { shown?.content?.invoke { done += it } } }
            }
        }
    }

    fun dialogs() = onAllNodes(isDialog()).fetchSemanticsNodes()

    /** Was an [label] nicht stimmt, sonst null. */
    fun fault(label: String, closes: Boolean): String? {
        val button = hasText(label) and hasClickAction() and hasAnyAncestor(isDialog())
        if (onAllNodes(button).fetchSemanticsNodes().size != 1) return "nicht da"
        if (onAllNodes(button and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) onNode(button).performScrollTo()
        val node = onNode(button).fetchSemanticsNode()
        val seen = node.boundsInRoot
        with(node.layoutInfo.density) {
            if (node.size.height < 40.dp.toPx() - 1) return "auf ${node.size.height.toDp()} gestaucht"
            if (seen.height < node.size.height - 1 || seen.width < node.size.width - 1) return "nur ${seen.height.toDp()} von ${node.size.height.toDp()} zu sehen"
        }
        val words = hasText(label) and hasAnyAncestor(hasClickAction()) and hasAnyAncestor(isDialog())
        runCatching { onNode(words, useUnmergedTree = true).assertFullyReadable() }.onFailure { return it.message }
        onNode(button).performClick()
        waitForIdle()
        if (help.isOpen) done += helpLabel
        return if (label in done || closes && dialogs().isEmpty()) null else "wirkt nicht"
    }

    /** Texte des offenen Dialogs, denen unten Zeilen fehlen. */
    fun cutTexts() = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) and hasAnyAncestor(isDialog()), useUnmergedTree = true)
        .fetchSemanticsNodes().mapNotNull { node ->
            val layout = mutableListOf<TextLayoutResult>().also { node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }.singleOrNull()
            layout?.takeIf { it.didOverflowHeight }?.layoutInput?.text?.text
        }

    val faults = mutableListOf<String>()
    cases.forEach { case ->
        (case.buttons + case.closing).forEach { label ->
            done.clear()
            help.close()
            shown = case
            round++
            waitForIdle()
            case.open?.let { onNode(hasText(it) and hasClickAction()).performScrollTo().performClick() }
            waitForIdle()
            if (label == (case.buttons + case.closing).first()) faults += cutTexts().map { "${case.name}, abgeschnitten: $it" }
            fault(label, closes = label in case.closing)?.let { faults += "${case.name}, „$label“: $it" }
            shown = null
            waitForIdle()
        }
    }
    assertTrue(faults.joinToString("\n", prefix = "Knöpfe nicht erreichbar:\n"), faults.isEmpty())
}

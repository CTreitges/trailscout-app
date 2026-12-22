package de.ctreitges.locuscraft.ui

import android.content.res.Resources
import android.os.Bundle
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.Announcer
import de.ctreitges.locuscraft.guide.VoiceStatus
import de.ctreitges.locuscraft.help.HelpController
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.help.HelpReader
import de.ctreitges.locuscraft.help.HelpTopic
import de.ctreitges.locuscraft.help.page
import de.ctreitges.locuscraft.navigation.Announcement
import de.ctreitges.locuscraft.ui.components.assertFullyReadable
import de.ctreitges.locuscraft.ui.components.needlesslySplitWords
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.guide.NavigationHub
import de.ctreitges.locuscraft.io.ImportHelp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Hilfe: jede Seite zeigt ihre Texte mit Knopfnamen, Zurück führt an die richtige Stelle, Vorlesen spricht die ganze Seite. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HelpScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private class FakeVoice(val onStatus: (VoiceStatus) -> Unit, val onIdle: () -> Unit) : Announcer {
        val said = mutableListOf<String>()
        var shutDown = false
        override fun say(announcements: List<Announcement>) {
            said += announcements.map { it.text }
        }
        override fun shutdown() {
            shutDown = true
        }
    }

    /** Lebenszyklus der App; „verlassen“ ist ON_STOP. */
    private val app = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }
    private val voices = mutableListOf<FakeVoice>()
    private val help = newHelp()
    private var navigating by mutableStateOf(false)
    private val resources: Resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources

    private fun newHelp() = HelpController(HelpReader(app.lifecycle) { onStatus, onIdle -> FakeVoice(onStatus, onIdle).also { voices += it } })

    private fun show(fontScale: Float = 1f) = rule.show(fontScale) { if (help.isOpen) HelpScreen(help, navigating) }

    private fun row(text: String) = rule.onNode(hasText(text) and hasClickAction())

    private fun walkThroughAllPages() {
        HelpTopic.entries.forEach { topic ->
            val page = topic.page()
            row(resources.getString(page.title)).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
            (page.steps + page.notes + page.trouble).forEach { line ->
                val text = line.resolve(resources)
                assertFalse("Platzhalter übrig: $text", "%" in text)
                rule.onNode(hasText(text)).performScrollTo().assertIsDisplayed()
            }
            rule.onNodeWithContentDescription("Zurück").performClick()
        }
        rule.onNodeWithText("Tippe auf ein Thema.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun everyPageOpensFromTheOverviewAndShowsItsTexts() {
        help.openOverview()
        show()
        walkThroughAllPages()
    }

    @Test
    fun everyPageIsReachableAtLargeFont() {
        help.openOverview()
        show(fontScale = 2f)
        walkThroughAllPages()
    }

    /** Wunsch des Besitzers, 22.12.2026: Die App hat keine Notfall-Seite mehr, auch nicht in der Hilfe. */
    @Test
    fun overviewAndPagesNameNoAlarmPage() {
        help.openOverview()
        show()
        row("Wetter und Internet").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("Notfall", substring = true, ignoreCase = true).assertCountEquals(0)
        val named = HelpTopic.entries.filter { "Notfall" in it.page().spoken(resources) }
        assertTrue("$named", named.isEmpty())
    }

    @Test
    fun mapPageIsFullyReadableAtLargeFont() {
        help.openOverview()
        help.choose(HelpTopic.MAP)
        show(fontScale = 2f)
        val page = HelpTopic.MAP.page()
        (page.steps + page.notes + page.trouble).forEach { line ->
            rule.onNodeWithText(line.resolve(resources), useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertFullyReadable()
        }
        rule.onNodeWithText(resources.getString(page.notesTitle!!), useUnmergedTree = true).performScrollTo().assertFullyReadable()
    }

    private fun layoutOf(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    /** Alle Seiten, nicht nur die Karte: „Pfeilspitze unten rechts“ steht auch in „Erste Schritte“ und „Wenn etwas nicht klappt“. */
    @Test
    fun noPageSplitsAWordThatFitsOnALine() {
        help.openOverview()
        show(fontScale = 2f)
        val split = HelpTopic.entries.flatMap { topic ->
            rule.runOnIdle { help.choose(topic) }
            val page = topic.page()
            (page.steps + page.notes + page.trouble).flatMap { line ->
                val layout = layoutOf(line.resolve(resources))
                assertFalse("$topic läuft über", layout.didOverflowHeight)
                layout.needlesslySplitWords().map { "$topic: $it" }
            }
        }
        assertTrue("Unnötig getrennt: $split", split.isEmpty())
    }

    /** Gegenprobe über viele Breiten: Der Ausgleich des Absatzes trennt passende Wörter, der Stil der Hilfe nie. */
    @Test
    fun helpStyleKeepsWordsWholeAtEveryWidth() {
        val text = resources.getString(R.string.help_map_3)
        var width by mutableStateOf(200.dp)
        var balanced by mutableStateOf(true)
        rule.show(2f) {
            val style = MaterialTheme.typography.bodyLarge
            Text(text, Modifier.width(width), style = if (balanced) style.hyphenated() else style.wholeWords())
        }
        fun splits(paragraph: Boolean) = (200..380 step 4).flatMap {
            rule.runOnIdle { width = it.dp; balanced = paragraph }
            layoutOf(text).needlesslySplitWords().map { word -> "$it dp: $word" }
        }
        assertTrue("Die Prüfung erkennt keine Trennung", splits(paragraph = true).isNotEmpty())
        assertEquals(emptyList<String>(), splits(paragraph = false))
    }

    @Test
    fun buttonNamesComeFromTheButtons() {
        help.open(HelpPlace.RECORDING_PANEL)
        show()
        rule.onNodeWithText("Tippe auf „Aufzeichnen“ und wähle „Wandern“ oder „Rad“.").assertIsDisplayed()
    }

    @Test
    fun questionMarkOpensThePageAndBackReturnsToTheScreen() {
        help.open(HelpPlace.PARKING)
        show()
        rule.onNodeWithText("Punkte und Parkplatz").assertIsDisplayed()
        rule.onNodeWithContentDescription("Zurück").performClick()
        rule.runOnIdle { assertFalse(help.isOpen) }
    }

    /** Prüfer TF-HELP: Wer aus der Hilfe zum Telefon wechselt, hätte die Stimme sonst im Gespräch. */
    @Test
    fun readingStopsWhenTheAppIsLeft() {
        rule.runOnUiThread { app.lifecycle.currentState = Lifecycle.State.RESUMED }
        help.open(HelpPlace.BACKUP)
        show()
        rule.onNodeWithText("Vorlesen").performClick()
        rule.runOnUiThread { app.lifecycle.currentState = Lifecycle.State.CREATED }
        assertTrue("Stimme spricht weiter", voices.single().shutDown)
        rule.onNodeWithText("Vorlesen").assertIsDisplayed()
    }

    @Test
    fun readsTheWholePageAndFreesTheVoiceAtTheEnd() {
        help.open(HelpPlace.BACKUP)
        show()
        rule.onNodeWithText("Vorlesen").performClick()
        rule.onNodeWithText("Stimme wird vorbereitet …").assertIsDisplayed()
        val voice = voices.single()
        val spoken = voice.said.single()
        assertTrue(spoken, spoken.startsWith("Sicherung und neues Handy.\nSchritt 1: Öffne „Menü“, „Hilfe“, „Einstellungen“ und dort „Sicherung“."))
        assertTrue(spoken, "Klappt nicht?" in spoken && spoken.endsWith("Kopiere sie noch einmal."))
        rule.runOnIdle { voice.onStatus(VoiceStatus.READY) }
        rule.onNodeWithText("Vorlesen beenden").assertIsDisplayed()
        rule.runOnIdle { voice.onIdle() }
        rule.onNodeWithText("Vorlesen").assertIsDisplayed()
        assertTrue(voice.shutDown)
    }

    /** Android nimmt höchstens 4000 Zeichen je Ansage an, sonst bliebe die Seite stumm. */
    @Test
    fun everyPageFitsIntoOneAnnouncement() {
        val tooLong = HelpTopic.entries.associateWith { it.page().spoken(resources).length }.filterValues { it >= 4000 }
        assertTrue("$tooLong", tooLong.isEmpty())
    }

    @Test
    fun leavingThePageStopsReading() {
        help.openOverview()
        help.choose(HelpTopic.MAP)
        show()
        rule.onNodeWithText("Vorlesen").performClick()
        rule.onNodeWithContentDescription("Zurück").performClick()
        rule.runOnIdle {
            assertTrue(voices.single().shutDown)
            assertTrue("zurück zur Übersicht", help.isOpen)
            assertNull(help.topic)
        }
    }

    @Test
    fun missingVoiceIsExplained() {
        help.open(HelpPlace.PLANNER)
        show()
        rule.onNodeWithText("Vorlesen").performClick()
        rule.runOnIdle { voices.single().onStatus(VoiceStatus.MISSING) }
        rule.onNodeWithText("Keine deutsche Stimme gefunden. Lade sie in den Android-Einstellungen unter „Sprachausgabe“.").assertIsDisplayed()
        rule.onNodeWithText("Vorlesen").assertIsDisplayed()
    }

    /** Sonst wartet „links abbiegen“, bis die Hilfeseite zu Ende gesprochen ist. */
    @Test
    fun navigationStopsReadingAndBlocksIt() {
        help.open(HelpPlace.MAP_ROTATION)
        show()
        rule.onNodeWithText("Vorlesen").performClick()
        navigating = true
        rule.onNodeWithText("Vorlesen geht erst wieder nach der Navigation, damit du keine Ansage verpasst.").assertIsDisplayed()
        rule.onNodeWithText("Vorlesen").assertIsNotEnabled()
        assertTrue(voices.single().shutDown)
    }

    /** Der Import ist eine eigene Activity; die Navigation läuft dabei weiter. */
    @Test
    fun helpInTheImportDoesNotReadWhileNavigating() {
        val view = GuidanceView(
            isTrack = false, title = null, line = emptyList(), lineVersion = 0, nextTurn = null, remainingM = 2300.0, remainingS = 2100.0,
            off = false, offsetM = 3.0, rerouting = false, beeline = null, finished = false, waitingForFix = false,
        )
        help.open(HelpPlace.IMPORT)
        try {
            rule.show(1f) { ImportHelp(help) }
            rule.onNodeWithText("Vorlesen").performClick()
            NavigationHub.publish(NavState(view))
            rule.onNodeWithText("Vorlesen").assertIsNotEnabled()
            assertTrue(voices.single().shutDown)
        } finally {
            NavigationHub.publish(null)
        }
    }

    @Test
    fun openPageSurvivesRotation() {
        help.openOverview()
        help.choose(HelpTopic.BACKUP)
        val saved = Bundle().also(help::saveState)
        val restored = newHelp().apply { restoreState(saved) }
        assertEquals(HelpTopic.BACKUP, restored.topic)
        restored.back()
        assertTrue("erst die Übersicht", restored.isOpen)
        restored.back()
        assertFalse(restored.isOpen)
    }

    /** Vor einem Update offen, danach gibt es die Seite nicht mehr: Übersicht statt Absturz. */
    @Test
    fun aRememberedPageThatNoLongerExistsOpensTheOverview() {
        val saved = Bundle().apply {
            putBoolean("help.open", true)
            putBoolean("help.overview", false)
            putString("help.topic", "REMOVED_PAGE")
        }
        help.restoreState(saved)
        show()
        row("Wetter und Internet").performScrollTo().assertIsDisplayed()
        help.back()
        assertFalse(help.isOpen)
    }
}

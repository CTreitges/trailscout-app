package de.ctreitges.locuscraft.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.coordinates.CoordinateError
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.share.LocationShare
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Koordinaten eingeben und „Standort teilen“ (M2a Teil 4): Fehlertext am Feld, Sprung nur mit gültiger Eingabe,
 * Zustand übersteht Drehen, Teilen-Intent mit dem ganzen Text als `text/plain`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoordinatesUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val fix = LocationFix(GeoPoint(50.38611, 7.01111), 7.6f, 1_764_610_330_000L)

    @Test
    fun invalidInputShowsErrorAtFieldAndDoesNotJump() {
        val coords = CoordinatesController().apply { openEntry() }
        val jumps = mutableListOf<GeoPoint>()
        rule.setContent { CoordinateEntryScreen(coords) { jumps += it } }
        rule.onNodeWithText("Breite und Länge").performTextReplacement("N 50° 61' E 6°")
        rule.onNodeWithText("Auf der Karte zeigen").performClick()
        rule.onNodeWithText("Minuten müssen unter 60 sein.").assertIsDisplayed()
        assertEquals(CoordinateError.MINUTES, coords.error)
        assertTrue(coords.entering)
        assertTrue(jumps.isEmpty())
    }

    @Test
    fun validInputJumpsAndClosesEntry() {
        val coords = CoordinatesController().apply { openEntry() }
        val jumps = mutableListOf<GeoPoint>()
        rule.setContent { CoordinateEntryScreen(coords) { jumps += it } }
        rule.onNodeWithText("Breite und Länge").performTextReplacement("50,38611 7,01111")
        rule.onNodeWithText("Auf der Karte zeigen").performClick()
        rule.waitForIdle()
        assertEquals(listOf(GeoPoint(50.38611, 7.01111)), jumps)
        assertEquals(GeoPoint(50.38611, 7.01111), coords.target)
        assertFalse(coords.entering)
    }

    /** Audit S6: Kopf mit Pfeil und Überschrift wie auf jedem Bildschirm; beide Wege schließen die Eingabe. */
    @Test
    fun arrowAndCancelCloseTheEntry() {
        val coords = CoordinatesController()
        rule.setContent { if (coords.entering) CoordinateEntryScreen(coords) {} }
        listOf(hasContentDescription("Zurück"), hasText("Abbrechen")).forEach { way ->
            rule.runOnIdle { coords.openEntry() }
            rule.onNodeWithText("Koordinaten eingeben").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            rule.onNode(way).performClick()
            rule.waitForIdle()
            assertFalse("$way", coords.entering)
        }
    }

    @Test
    fun typingClearsTheError() {
        val coords = CoordinatesController().apply { openEntry() }
        coords.edit("x")
        assertNull(coords.submit())
        assertEquals(CoordinateError.UNKNOWN_CHARACTER, coords.error)
        coords.edit("50.3 6.9")
        assertNull(coords.error)
    }

    @Test
    fun panelOffersStartAndDestinationAndShowsMissingStart() {
        var start = 0
        var destination = 0
        rule.setContent {
            MapWithWork(
                targetWork(
                    GeoPoint(50.38611, 7.01111), label = null, noStart = true, navigating = false,
                    TargetActions(onStart = { start++ }, onDestination = { destination++ }),
                ),
            )
        }
        rule.onNodeWithText("N 50,38611°   O 7,01111°").assertIsDisplayed()
        rule.onNodeWithText("N 50° 23,167' O 7° 0,667'").assertIsDisplayed()
        rule.onNodeWithText("Es fehlt ein Start", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Als Start").performClick()
        rule.onNodeWithText("Route hierher").performClick()
        assertEquals(1, start)
        assertEquals(1, destination)
    }

    @Test
    fun stateSurvivesRotation() {
        val coords = CoordinatesController()
        coords.edit("50.3 6.9")
        coords.submit()
        coords.openShare()
        coords.openEntry()
        coords.edit("N 50")
        val bundle = Bundle().also { coords.saveState(it) }
        val restored = CoordinatesController().apply { restoreState(bundle) }
        assertEquals(GeoPoint(50.3, 6.9), restored.target)
        assertTrue(restored.entering)
        assertTrue(restored.sharing)
        assertEquals("N 50", restored.input)
    }

    /** Review PR #16: Fehler am Feld und Hinweis „fehlt ein Start“ gingen beim Drehen verloren. */
    @Test
    fun errorAndNoticeSurviveRotation() {
        val coords = CoordinatesController().apply { openEntry() }
        coords.edit("N 50 60 E 6")
        assertNull(coords.submit())
        coords.noStart()
        val bundle = Bundle().also { coords.saveState(it) }
        val restored = CoordinatesController().apply { restoreState(bundle) }
        assertEquals(CoordinateError.MINUTES, restored.error)
        assertEquals(CoordinateNotice.NO_START, restored.notice)
    }

    /**
     * Review PR #16: Liegt ein anderer Bildschirm oben (z. B. „Aufzeichnung speichern“ nach Stopp per Benachrichtigung),
     * schloss Zurück unsichtbar den Koordinaten- bzw. Teilen-Bildschirm darunter.
     */
    @Test
    fun backOnlyWhenCoordinatesAreOnTop() {
        val sharing = CoordinatesController().apply { openShare() }
        assertTrue(sharing.handlesBack(onTop = true))
        assertFalse(sharing.handlesBack(onTop = false))
        val entering = CoordinatesController().apply { openEntry() }
        assertFalse(entering.handlesBack(onTop = false))
        val target = CoordinatesController().apply { edit("50.3 6.9"); submit() }
        assertTrue(target.handlesBack(onTop = true))
        assertFalse(target.handlesBack(onTop = false))
        assertFalse(CoordinatesController().handlesBack(onTop = true))
    }

    @Test
    fun shareScreenShowsBigCoordinatesAndShares() {
        val shared = mutableListOf<LocationFix>()
        rule.mainClock.autoAdvance = false // der Bildschirm tickt jede Sekunde; ohne Vorlauf kein Endlos-Warten
        rule.setContent {
            LocationShareScreen(fix = { fix }, hasPermission = true, onShare = { shared += it }, onAllowLocation = {}, onClose = {})
        }
        rule.onNodeWithText("N 50,38611°").assertIsDisplayed()
        rule.onNodeWithText("O 7,01111°").assertIsDisplayed()
        rule.onNodeWithText("Genauigkeit ± 8 m").assertIsDisplayed()
        rule.onNodeWithText("Achtung: Der Standort ist", substring = true).assertIsDisplayed() // Messung liegt in der Vergangenheit
        rule.onNodeWithText("Teilen …").performClick()
        assertEquals(listOf(fix), shared)
    }

    @Test
    fun shareScreenWithoutPermissionOffersPermission() {
        var asked = 0
        rule.mainClock.autoAdvance = false // der Bildschirm tickt jede Sekunde; ohne Vorlauf kein Endlos-Warten
        rule.setContent {
            LocationShareScreen(fix = { null }, hasPermission = false, onShare = {}, onAllowLocation = { asked++ }, onClose = {})
        }
        rule.onNodeWithText("Ohne Standort-Erlaubnis", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Standort erlauben").performClick()
        assertEquals(1, asked)
    }

    /** Audit S4: Nach einer Ablehnung zeigt Android keinen Dialog mehr, „Standort erlauben“ wirkte tot. */
    @Test
    fun shareScreenAfterDenialLeadsToTheSettings() {
        var asked = 0
        var settings = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            LocationShareScreen(
                fix = { null }, hasPermission = false, onShare = {}, onAllowLocation = { asked++ }, onClose = {},
                denied = true, onOpenAppSettings = { settings++ },
            )
        }
        rule.onNodeWithText("Der Standort ist nicht erlaubt.", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Standort erlauben").assertDoesNotExist()
        rule.onNodeWithText("Einstellungen öffnen").performClick()
        assertEquals(1, settings)
        assertEquals(0, asked)
    }

    @Test
    fun shareScreenNamesTheSwitchedOffLocationInsteadOfSearching() {
        var settings = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            LocationShareScreen(
                fix = { null }, hasPermission = true, onShare = {}, onAllowLocation = {}, onClose = {},
                locationOn = false, onLocationSettings = { settings++ },
            )
        }
        rule.onNodeWithText("Der Standort ist am Handy ausgeschaltet.").assertIsDisplayed()
        rule.onNodeWithText("Suche GPS-Signal", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Standort einschalten").performClick()
        assertEquals(1, settings)
    }

    @Test
    fun shareScreenWithoutFixSearches() {
        rule.mainClock.autoAdvance = false // der Bildschirm tickt jede Sekunde; ohne Vorlauf kein Endlos-Warten
        rule.setContent {
            LocationShareScreen(fix = { null }, hasPermission = true, onShare = {}, onAllowLocation = {}, onClose = {})
        }
        rule.onNodeWithText("Suche GPS-Signal", substring = true).assertIsDisplayed()
    }

    @Test
    fun shareScreenShowsTheFirstFixByItself() {
        var current: LocationFix? = null
        rule.mainClock.autoAdvance = false
        rule.setContent {
            LocationShareScreen(fix = { current }, hasPermission = true, onShare = {}, onAllowLocation = {}, onClose = {})
        }
        rule.onNodeWithText("Suche GPS-Signal", substring = true).assertIsDisplayed()
        current = fix
        rule.mainClock.advanceTimeBy(2_000)
        rule.onNodeWithText("N 50,38611°").assertIsDisplayed()
    }

    @Test
    fun shareIntentIsPlainTextWithEveryPart() {
        val chooser = shareLocationIntent(context, fix)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        // Mit nur einer Text-App sprang Android direkt hinein: Der Standort ging ohne Wahl an diese App.
        assertFalse(chooser.getBooleanExtra(Intent.EXTRA_AUTO_LAUNCH_SINGLE_CHOICE, true))
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals("Mein Standort", send.getStringExtra(Intent.EXTRA_SUBJECT))
        assertNull(send.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)) // nur Text, keine Datei
        val text = send.getStringExtra(Intent.EXTRA_TEXT)!!
        for (part in listOf(
            "Mein Standort:",
            "50.38611, 7.01111",
            "N 50° 23,167' O 7° 0,667'",
            "Genauigkeit ± 8 m, gemessen ",
            "https://www.openstreetmap.org/?mlat=50.38611&mlon=7.01111#map=17/50.38611/7.01111",
            "geo:50.38611,7.01111?q=50.38611,7.01111",
        )) {
            assertTrue("„$part“ fehlt in:\n$text", text.contains(part))
        }
    }

    @Suppress("DEPRECATION")
    private fun sharedText(fix: LocationFix) =
        shareLocationIntent(context, fix).getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.getStringExtra(Intent.EXTRA_TEXT)!!

    /** Der Empfänger sieht die Warnung auf dem Bildschirm nicht (Prüfer TF-SAFE). */
    @Test
    fun sharedTextSaysWhenThePositionIsOnlyApproximate() {
        fun text(accuracyM: Float?) = sharedText(fix.copy(accuracyM = accuracyM, timeMillis = System.currentTimeMillis()))
        val warning = "Achtung, nur ungefährer Standort. Er kann weit daneben liegen."
        assertTrue(text(1_500f), text(1_500f).startsWith(warning))
        for (exact in listOf(8f, 200f, null)) assertFalse(text(exact), warning in text(exact))
    }

    @Test
    fun sharedTextOfAnOldPositionStartsWithTheWarning() {
        val text = sharedText(fix) // gemessen 2025
        assertTrue(text, text.startsWith("Achtung, alter Standort vom ${LocationShare.time(fix.timeMillis)}.\nMein Standort:"))
        assertTrue(text, "50.38611, 7.01111" in text)
        assertTrue(sharedText(fix.copy(timeMillis = System.currentTimeMillis())).startsWith("Mein Standort:"))
    }
}

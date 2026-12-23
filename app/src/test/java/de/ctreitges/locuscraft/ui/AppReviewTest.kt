package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.coordinates.CoordinateFormat
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.ui.library.detailLine
import de.ctreitges.locuscraft.points.PointForm
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.recording.SaveForm
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.settings.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset

/**
 * App-Prüfung 02.12. (design-workflow Pfad A, Bericht in den Arbeitsunterlagen): die umgesetzten Befunde F3, F5, F6,
 * F10, F11, F12 und F17. F1 prüft LibraryShareTest, F7 OutlinedButtonBorderTest, F8 LibraryShareTest; F2/F4/F9 sind
 * reine Optik (Nachher-Fotos aus dem Container).
 */
// Context7: Compose Testing „Migrate to v2 testing APIs“ — androidx.compose.ui.test.junit4.v2.createComposeRule.
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
// Context7: Robolectric GraphicsMode — NATIVE misst echte Textbreiten (Umbruch, große Schrift).
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppReviewTest {
    @get:Rule
    val rule = createComposeRule()

    /** Sechs Ordner, einer mit langem Datumsnamen. */
    private val folders = listOf("2026-11-30_23-19_001", "Eifel", "Import KML", "Ahrtal", "Nürburgring", "Mosel")

    // F3: Datum nicht doppelt

    @Test
    fun dateIsLeftOutWhenTheNameAlreadyHasIt() {
        assertEquals("174 m · 0:02:53", detailLine(null, "174 m · 0:02:53", "Aufzeichnung 01.12.2026 14:02", "01.12.2026 14:02"))
    }

    @Test
    fun dateStaysWhenTheNameHasNone() {
        assertEquals("827 m · 0:03:24 · 30.11.2026 23:19", detailLine(null, "827 m · 0:03:24", "2026-11-30 23:19", "30.11.2026 23:19"))
        assertEquals("Geplante Route · 01.12.2026 10:00", detailLine("Geplante Route", null, "Runde", "01.12.2026 10:00"))
    }

    @Test
    fun onlyDateInNameAndNoValuesGivesEmptyLine() {
        assertEquals("", detailLine(null, null, "Aufzeichnung 01.12.2026 14:02", "01.12.2026 14:02"))
    }

    // F6 + F17: Ordner-Vorschläge umbrechen, freiwillige Felder markiert

    @Test
    fun saveFormShowsEveryFolderSuggestionAndMarksDescriptionOptional() {
        rule.setContent {
            SaveTrackScreen(
                title = "Track bearbeiten",
                initial = SaveForm("Aufzeichnung", "", TrackActivity.WALK, "Neuer Ordner"),
                summary = "0 m · 0:00:19",
                folders = folders,
                onSave = {},
                onCancel = {},
            )
        }
        folders.forEach { rule.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed().assertInsideRoot() }
        rule.onNodeWithText("Beschreibung (optional)", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun pointFormShowsEveryFolderSuggestionAndMarksNoteOptional() {
        rule.setContent {
            PointEditScreen(
                initial = PointForm("Punkt", PointSymbol.entries.first(), "", "Neuer Ordner"),
                isNew = true,
                coordinates = CoordinateFormat.line(GeoPoint(50.38611, 7.0111)),
                folders = folders,
                onSave = {},
                onCancel = {},
                onDelete = null,
            )
        }
        folders.forEach { rule.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed().assertInsideRoot() }
        rule.onNodeWithText("Notiz (optional)", useUnmergedTree = true).assertIsDisplayed()
        // Review PR #20: mit vielen Ordnern rutschten Speichern/Abbrechen unter den Bildrand — jetzt fest unten.
        val root = rule.onRoot().getBoundsInRoot()
        listOf("Speichern", "Abbrechen").forEach {
            val bounds = rule.onNodeWithText(it).assertIsDisplayed().getBoundsInRoot()
            assertTrue("$it nicht ganz sichtbar: $bounds in $root", bounds.bottom <= root.bottom)
        }
    }

    // F10: Planer-Dialog geordnet

    @Test
    fun plannerCloseDialogStacksKeepSaveDiscardFullWidth() {
        rule.setContent { PlannerCloseDialog(canSave = true, onSave = {}, onDiscard = {}, onKeep = {}) }
        val keep = rule.onNodeWithText("Weiter planen").getBoundsInRoot()
        val save = rule.onNodeWithText("Speichern").getBoundsInRoot()
        val discard = rule.onNodeWithText("Verwerfen").getBoundsInRoot()
        assertTrue("Weiter planen oben", keep.bottom <= save.top)
        assertTrue("Verwerfen ganz unten", save.bottom <= discard.top)
        // Review PR #20: „Weiter planen“ war durch ein Innen-Padding nur 48 statt 56 dp hoch.
        assertTrue("Weiter planen niedriger als Speichern", keep.bottom - keep.top >= save.bottom - save.top)
    }

    // F3 (Review PR #20): eingelesene Tracks heißen oft „2026-11-30 23:19“ — auch dann kein zweites Datum.

    @Test
    fun isoDateInNameAlsoCountsAsDate() {
        assertEquals(
            "827 m · 0:03:24",
            detailLine(null, "827 m · 0:03:24", "2026-11-30 23:19", "30.11.2026 23:19", "2026-11-30 23:19"),
        )
        assertEquals(
            "827 m · 0:03:24 · 30.11.2026 23:19",
            detailLine(null, "827 m · 0:03:24", "Runde Eifel", "30.11.2026 23:19", "2026-11-30 23:19"),
        )
    }

    @Test
    fun isoDateTimeFormat() {
        assertEquals("2026-11-30 23:19", LiveFormat.isoDateTime(1796080740000L, ZoneOffset.UTC))
        assertEquals("30.11.2026 23:19", LiveFormat.dateTime(1796080740000L, ZoneOffset.UTC))
    }

    // F2 (Review PR #20): Quellenangabe bleibt bei großer Schrift klein und einzeilig im Streifen unter den Knöpfen.

    @Test
    fun attributionStaysSmallAtLargeFont() {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) { MapAttribution() }
        }
        val bounds = rule.onNodeWithText("© OpenStreetMap-Mitwirkende").getBoundsInRoot()
        assertTrue("Quellenangabe zu hoch: ${bounds.bottom - bounds.top}", bounds.bottom - bounds.top <= 28.dp)
        assertTrue("Quellenangabe zu breit: ${bounds.right - bounds.left}", bounds.right - bounds.left <= 260.dp)
    }

    // F11: Beispiele bleiben bei Fehler

    @Test
    fun examplesStayVisibleNextToTheError() {
        val coords = CoordinatesController().apply { openEntry() }
        rule.setContent { CoordinateEntryScreen(coords) {} }
        rule.onNodeWithText("Breite und Länge").performTextReplacement("abc")
        rule.onNodeWithText("Auf der Karte zeigen").performClick()
        rule.onNodeWithText("Unbekanntes Zeichen", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Zum Beispiel", substring = true).assertIsDisplayed()
    }

    // F12: Koordinaten überall gleich

    @Test
    fun coordinateLineMatchesLocationShare() {
        assertEquals("N 50,38611°   O 7,01110°", CoordinateFormat.line(GeoPoint(50.38611, 7.0111)))
        assertEquals("S 33,85680°   W 70,66930°", CoordinateFormat.line(GeoPoint(-33.8568, -70.6693)))
    }

    // F5: Version in den Einstellungen

    @Test
    fun settingsShowTheVersionOnTheAboutPage() {
        rule.setContent {
            SettingsScreen(
                state = SettingsState(emptyList(), null, false, null, RoutingDataState(emptyList(), null, null), "TrailScout 0.1.0"),
                actions = SettingsActions({}, {}, {}, RoutingDataActions({}, {}, {})),
                startPage = SettingsPage.ABOUT,
            )
        }
        rule.onNodeWithText("TrailScout 0.1.0").assertIsDisplayed()
    }

    @Test
    fun settingsWithoutVersionShowNoEmptyLine() {
        rule.setContent {
            SettingsScreen(
                state = SettingsState(emptyList(), null, false, null, RoutingDataState(emptyList(), null, null)),
                actions = SettingsActions({}, {}, {}, RoutingDataActions({}, {}, {})),
                startPage = SettingsPage.ABOUT,
            )
        }
        rule.onNodeWithText("Über TrailScout").assertIsDisplayed() // nur der Seitenkopf nennt die App
        rule.onAllNodesWithText("TrailScout", substring = true).assertCountEquals(1)
    }

    private fun SemanticsNodeInteraction.assertInsideRoot(): SemanticsNodeInteraction {
        val root = rule.onRoot().getBoundsInRoot()
        val bounds = getBoundsInRoot()
        assertTrue("rechts abgeschnitten: $bounds in $root", bounds.right <= root.right)
        return this
    }
}

/** Text einer Zeile ist nicht mit „…“ gekürzt (getTextLayoutResult der Semantik). */
fun SemanticsNodeInteraction.assertNotEllipsized(): SemanticsNodeInteraction {
    val layouts = mutableListOf<TextLayoutResult>()
    fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    val layout = layouts.single()
    assertFalse("Text gekürzt: ${layout.layoutInput.text}", (0 until layout.lineCount).any { layout.isLineEllipsized(it) })
    return this
}

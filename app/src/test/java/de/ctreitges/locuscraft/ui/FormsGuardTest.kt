package de.ctreitges.locuscraft.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.GeoDocument
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.io.TrackImageFile
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.points.PointForm
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.recording.SaveForm
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.assertFullyReadable
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Kein Formular verliert Eingaben still (S1): geändert fragt, unverändert schließt sofort, gleich über Zurück-Geste,
 * Zurück-Pfeil und „Abbrechen“. Dazu die Formulare bei 200 % Schrift und quer (S16).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
// Context7: Robolectric GraphicsMode — NATIVE misst echte Textbreiten (Umbruch, große Schrift).
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FormsGuardTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var closed = 0
    private val saved = mutableListOf<Any>()
    private val exits = listOf<Pair<String, () -> Unit>>(
        "Zurück-Geste" to { rule.waitForIdle(); rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() },
        "Zurück-Pfeil" to { rule.onNodeWithContentDescription("Zurück").performClick() },
        "Abbrechen" to { rule.onNodeWithText("Abbrechen").performClick() },
    )

    private val pointForm = PointForm("Blick", PointSymbol.PIN, "", "Meine Punkte")
    private val folders = listOf(FolderEntity(id = 7, name = "Eifel"), FolderEntity(id = 8, name = "Meine Tracks"))
    private val track = TrackEntity(id = 2, name = "Runde", startedAtMillis = 0, folderId = 8)
    private val importPreview = ImportState.Preview(GeoDocument("Tour", emptyList(), emptyList()), GeoFormat.GPX, "tour.gpx", "tour")

    @Composable
    private fun Point(initial: PointForm = pointForm, photoChanged: Boolean = false, onCancel: () -> Unit = { closed++ }) = PointEditScreen(
        initial, isNew = true, coordinates = "50,1 6,9", folders = listOf("Eifel"), onSave = { saved += it }, onCancel = onCancel,
        onDelete = null, photoChanged = photoChanged,
    )

    @Composable
    private fun Track() = TrackEditScreen(track, folders, onSave = { saved += it }, onCancel = { closed++ })

    @Composable
    private fun Route() = SaveTrackScreen(
        "Route speichern", SaveForm("Route", "", TrackActivity.WALK, "Routen"), "5 km", listOf("Eifel"),
        onSave = { saved += it }, onCancel = { closed++ }, discardText = "Die Route bleibt im Planer.",
    )

    @Composable
    private fun Import() = ImportScreen(importPreview, listOf("Eifel"), ImportActions({ saved += it }, {}, { closed++ }, {}))

    private fun field(text: String) = rule.onNode(hasSetTextAction() and hasText(text))
    private fun inDialog(text: String) = rule.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    /** Unverändert schließt jeder Weg sofort. */
    private fun closesWithoutQuestion(title: String = "Änderungen speichern?") = exits.forEachIndexed { i, (name, leave) ->
        leave()
        rule.waitForIdle()
        rule.onNodeWithText(title).assertDoesNotExist()
        assertEquals(name, i + 1, closed)
    }

    /** Geändert fragt jeder Weg; „Weiter bearbeiten“ behält die Eingabe, erst „Verwerfen“ schließt. */
    private fun asksFirst(changedText: String, title: String = "Änderungen speichern?") {
        exits.forEach { (name, leave) ->
            leave()
            inDialog(title).assertIsDisplayed()
            assertEquals("$name verwirft ohne Rückfrage", 0, closed)
            inDialog("Weiter bearbeiten").performClick()
            rule.onNodeWithText(title).assertDoesNotExist()
            field(changedText).assertExists()
        }
        exits.first().second()
        inDialog("Verwerfen").performClick()
        assertEquals(1, closed)
        assertEquals(emptyList<Any>(), saved)
    }

    // --- Rückfrage (S1) ---

    @Test
    fun unchangedPointClosesAtOnce() {
        rule.setContent { Point() }
        closesWithoutQuestion()
    }

    @Test
    fun changedPointAsksOnEveryWayOut() {
        rule.setContent { Point() }
        field("Blick").performTextReplacement("Burgblick")
        asksFirst("Burgblick")
    }

    @Test
    fun questionCanSaveThePoint() {
        rule.setContent { Point() }
        field("Blick").performTextReplacement("Burgblick")
        exits.first().second()
        inDialog("Speichern").performClick()
        assertEquals(listOf(pointForm.copy(name = "Burgblick")), saved)
        assertEquals(0, closed)
    }

    @Test
    fun otherSymbolCountsAsChange() {
        rule.setContent { Point() }
        val other = PointSymbol.entries.first { it != PointSymbol.PIN }
        rule.onNodeWithContentDescription(rule.activity.getString(other.label)).performScrollTo().performClick()
        exits.first().second()
        inDialog("Änderungen speichern?").assertIsDisplayed()
        assertEquals(0, closed)
    }

    /** Die Datei verschwindet erst mit der Entscheidung (Löschen macht das Schließen, siehe FormsGuardPhotoTest). */
    @Test
    fun newPhotoStaysUntilTheDecision() {
        val photo = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "neu.jpg").apply { writeText("jpeg") }
        rule.setContent { Point(photoChanged = true, onCancel = { closed++; photo.delete() }) }
        exits.forEach { (name, leave) ->
            leave()
            rule.waitForIdle()
            assertTrue("$name löscht das Foto", photo.exists())
            inDialog("Weiter bearbeiten").performClick()
        }
        exits.first().second()
        inDialog("Verwerfen").performClick()
        assertEquals(1, closed)
        assertTrue("erst jetzt gelöscht", !photo.exists())
    }

    /** Der Ordner-Vorschlag lädt nach: Das ist keine Änderung des Nutzers. */
    @Test
    fun lateFolderSuggestionIsNoChange() {
        var initial by mutableStateOf(pointForm.copy(folder = ""))
        rule.setContent { Point(initial) }
        rule.runOnUiThread { initial = pointForm }
        rule.waitForIdle()
        field("Meine Punkte").assertExists()
        closesWithoutQuestion()
    }

    @Test
    fun ownFolderSurvivesRotationAndLateSuggestion() {
        var initial by mutableStateOf(pointForm.copy(folder = "Alt"))
        val restoration = StateRestorationTester(rule)
        restoration.setContent { Point(initial) }
        field("Alt").performTextReplacement("Ahrtal")
        restoration.emulateSavedInstanceStateRestore()
        rule.runOnUiThread { initial = pointForm }
        rule.waitForIdle()
        field("Ahrtal").assertExists()
    }

    @Test
    fun unchangedTrackClosesAtOnce() {
        rule.setContent { Track() }
        closesWithoutQuestion()
    }

    @Test
    fun changedTrackAsksOnEveryWayOut() {
        rule.setContent { Track() }
        field("Runde").performTextReplacement("Seerunde")
        asksFirst("Seerunde")
    }

    @Test
    fun unchangedRouteClosesAtOnce() {
        rule.setContent { Route() }
        closesWithoutQuestion()
    }

    @Test
    fun changedRouteAsksAndSaysTheRouteStays() {
        rule.setContent { Route() }
        field("Route").performTextReplacement("Seeroute")
        exits.first().second()
        inDialog("Die Route bleibt im Planer.").assertIsDisplayed()
        inDialog("Weiter bearbeiten").performClick()
        asksFirst("Seeroute")
    }

    @Test
    fun unchangedImportClosesAtOnce() {
        rule.setContent { Import() }
        closesWithoutQuestion("Datei jetzt übernehmen?")
    }

    @Test
    fun changedImportFolderAsksOnEveryWayOut() {
        rule.setContent { Import() }
        rule.onNodeWithText("Eifel").performClick()
        asksFirst("Eifel", "Datei jetzt übernehmen?")
    }

    @Test
    fun questionCanImport() {
        rule.setContent { Import() }
        rule.onNodeWithText("Eifel").performClick()
        exits.first().second()
        inDialog("Übernehmen").performClick()
        assertEquals(listOf("Eifel"), saved)
    }

    // --- Einheitlich: Knöpfe fest unten (S21) ---

    @Test
    fun importButtonsStayVisibleWithManyFolders() {
        rule.setContent {
            ImportScreen(importPreview, List(60) { "Ordner Nummer $it" }, ImportActions({ saved += it }, {}, { closed++ }, {}))
        }
        rule.onNodeWithText("Übernehmen").assertIsDisplayed().performClick()
        assertEquals(listOf("tour"), saved)
        // Umbrechend statt seitlich: Auch der letzte Ordner ist nach unten erreichbar.
        val first = rule.onNodeWithText("Ordner Nummer 0").getUnclippedBoundsInRoot()
        val last = rule.onNodeWithText("Ordner Nummer 59").getUnclippedBoundsInRoot()
        assertTrue("letzter Ordner steht in derselben Reihe: $last", last.top > first.bottom)
        rule.onNodeWithText("Ordner Nummer 59").performScrollTo().assertIsDisplayed().performClick()
        field("Ordner Nummer 59").assertExists()
    }

    // --- 200 % Schrift und quer (S16) ---

    @Test
    fun symbolTilesGrowWithTheFont() {
        rule.show(2f) { Point() }
        val tile = rule.onNodeWithContentDescription("Stecknadel").performScrollTo().getBoundsInRoot()
        val height = tile.bottom - tile.top
        assertTrue("Kachel bleibt $height hoch, der Text wird abgeschnitten", height > 76.dp)
    }

    @Test
    fun symbolNamesAreReadableAtNormalFont() = symbolNamesAreReadable(1f)

    @Test
    fun symbolNamesAreReadableAtDoubleFont() = symbolNamesAreReadable(2f)

    private fun symbolNamesAreReadable(fontScale: Float) {
        rule.show(fontScale) { Point() }
        PointSymbol.entries.forEach { readable(rule.activity.getString(it.label)) }
    }

    @Test
    fun photoButtonsAreReadableAtDoubleFont() {
        rule.show(2f) { PointPhotoSection(photo = null, busy = false, hint = null, onTake = {}, onPick = {}, onRemove = {}) }
        listOf("Foto aufnehmen", "Foto wählen").forEach { rule.onNodeWithText(it, useUnmergedTree = true).assertFullyReadable() }
    }

    @Test
    fun coordinateButtonsAreReadableAtDoubleFont() {
        rule.show(2f) { MapWithWork(targetWork(GeoPoint(50.2, 6.8), label = null, noStart = false, navigating = false, TargetActions())) }
        listOf("Als Start", "Route hierher", "Mehr").forEach { rule.onNodeWithText(it, useUnmergedTree = true).assertFullyReadable() }
    }

    /** Nebeneinander zerbrach „aufnehmen“ bei großer Schrift mitten im Wort. */
    @Test
    fun photoButtonsStandBelowEachOtherAtDoubleFont() {
        rule.show(2f) { PointPhotoSection(photo = null, busy = false, hint = null, onTake = {}, onPick = {}, onRemove = {}) }
        val take = rule.onNodeWithText("Foto aufnehmen").getBoundsInRoot()
        val pick = rule.onNodeWithText("Foto wählen").getBoundsInRoot()
        assertTrue("„Foto wählen“ $pick steht neben $take", pick.top >= take.bottom)
        assertEquals("volle Breite", take.right - take.left, pick.right - pick.left)
    }

    private fun readable(text: String): SemanticsNodeInteraction =
        rule.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertIsDisplayed().also { it.assertFullyReadable() }

    @Test
    @Config(qualifiers = "w914dp-h411dp-land")
    fun imagePreviewKeepsItsHeightInLandscapeAtDoubleFont() {
        val file = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "quer.png")
        file.outputStream().use { Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val image = TrackImageFile(file, withProfile = false)
        rule.show(2f) { TrackImageScreen(TrackImageState.Ready(image), onShare = { saved += it }, onClose = { closed++ }) }
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("Vorschau des Bildes", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // 240 dp abzüglich des Rands von 12 dp oben und unten.
        rule.onNodeWithContentDescription("Vorschau des Bildes", substring = true).assertHeightIsAtLeast(216.dp)
        rule.onNodeWithText("Teilen …").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf<Any>(image), saved)
        rule.onNodeWithText("Schließen").performScrollTo().performClick()
        assertEquals(1, closed)
    }
}

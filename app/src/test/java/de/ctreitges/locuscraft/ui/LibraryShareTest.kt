package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.FolderGroup
import de.ctreitges.locuscraft.library.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Track direkt aus der Bibliothek teilen (ohne erst den Track zu öffnen), „Ordner teilen“ bleibt, ist
 * aber kleiner und steht nicht dicht neben „Ordner löschen“. Teilen im Track-Dialog und „Track öffnen“ bleiben.
 */
// Context7: Compose Testing „Migrate to v2 testing APIs“ — androidx.compose.ui.test.junit4.v2.createComposeRule;
// ui-test-manifest (debug) stellt die leere ComponentActivity für createComposeRule bereit.
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
// Context7: Robolectric GraphicsMode — LEGACY misst Text als No-op-Fake; NATIVE misst echte Textbreiten (große Schrift).
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryShareTest {
    @get:Rule
    val rule = createComposeRule()

    private val shared = mutableListOf<Pair<ExportTarget, GeoFormat>>()
    private val images = mutableListOf<Long>()
    private val folder = FolderEntity(id = 7, name = "Eifel")
    private val tracks = listOf(
        TrackEntity(id = 1, name = "Runde A", startedAtMillis = 0, folderId = 7),
        TrackEntity(id = 2, name = "Runde B", startedAtMillis = 0, folderId = 7),
    )

    private fun noActions() = LibraryActions(
        onBack = {},
        onFolderVisible = { _, _ -> },
        onTrackVisible = { _, _ -> },
        onPointVisible = { _, _ -> },
        onShowTrack = {},
        onEditPoint = {},
        onDeleteTrack = {},
        onDeleteFolder = {},
        onShare = { target, format -> shared += target to format },
        onImportFile = {},
        onShareImage = { images += it },
    )

    private fun show(fontScale: Float = 1f) {
        val actions = noActions()
        rule.setContent {
            // Große Systemschrift (ältere Nutzer vergrößern sie oft) über die Dichte nachstellen.
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                LibraryScreen(listOf(FolderGroup(folder, tracks, emptyList())), emptyMap(), null, actions)
            }
        }
    }

    private fun trackShare(name: String) = rule.onNode(hasContentDescription("Track teilen: $name"))

    @Test
    fun activitySymbolIsReadOut() {
        // Review PR #18: früher las der Vorleser das Emoji 🥾 mit; das Symbol nennt die Aktivität jetzt selbst.
        show()
        rule.onAllNodes(hasContentDescription("Wandern"), useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun everyTrackRowHasItsOwnShareButton() {
        show()
        rule.onAllNodes(hasContentDescription("Track teilen", substring = true)).assertCountEquals(2)
        trackShare("Runde A").assertIsDisplayed()
        trackShare("Runde B").assertIsDisplayed()
    }

    @Test
    fun trackShareButtonIsLargeEnoughToHit() {
        show()
        trackShare("Runde A").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun trackShareButtonOpensFormatChoiceAndSharesThatTrack() {
        show()
        trackShare("Runde B").performClick()
        rule.onNodeWithText("Auf der Karte zeigen").assertDoesNotExist()
        rule.onNodeWithText("Als welche Datei teilen?").assertIsDisplayed()
        rule.onNodeWithText("GPX – für Locus und die meisten Apps").performClick()
        assertEquals(listOf(ExportTarget.Track(2) to GeoFormat.GPX), shared)
    }

    @Test
    fun tappingTheTrackStillOpensTrackDialogWithShare() {
        show()
        rule.onNodeWithText("Runde A").performClick()
        rule.onNodeWithText("Auf der Karte zeigen").assertIsDisplayed()
        rule.onNodeWithText("Teilen").performClick()
        rule.onNodeWithText("KML – für Google Earth").performClick()
        assertEquals(listOf(ExportTarget.Track(1) to GeoFormat.KML), shared)
    }

    @Test
    fun folderShareStaysAndSharesTheFolder() {
        show()
        rule.onAllNodesWithText("Ordner teilen").assertCountEquals(1)
        rule.onNodeWithText("Ordner teilen").performClick()
        rule.onNodeWithText("GPX – für Locus und die meisten Apps").performClick()
        assertEquals(listOf(ExportTarget.Folder(7, "Eifel") to GeoFormat.GPX), shared)
    }

    /** F35: ein Track bietet zusätzlich „Bild“ an; GPX bleibt der erste, gefüllte Knopf. */
    @Test
    fun trackShareOffersImage() {
        show()
        trackShare("Runde B").performClick()
        rule.onNodeWithText("GPX – für Locus und die meisten Apps").assertIsDisplayed()
        rule.onNodeWithText("Bild – Karte, Werte und Höhenprofil").performClick()
        assertEquals(listOf(2L), images)
        assertEquals(emptyList<Pair<ExportTarget, GeoFormat>>(), shared)
        rule.onNodeWithText("Als welche Datei teilen?").assertDoesNotExist()
    }

    @Test
    fun folderShareHasNoImage() {
        show()
        rule.onNodeWithText("Ordner teilen").performClick()
        rule.onNodeWithText("GPX – für Locus und die meisten Apps").assertIsDisplayed()
        rule.onNodeWithText("Bild – Karte, Werte und Höhenprofil").assertDoesNotExist()
    }

    @Test
    fun folderShareKeepsDistanceFromFolderDelete() = assertFolderButtonsApart(fontScale = 1f)

    /** Review PR #12: bei großer Schrift fraß der Abstandshalter nichts mehr übrig, die Knöpfe rückten auf 16 dp. */
    @Test
    fun folderShareKeepsDistanceFromFolderDeleteAtLargeFont() = assertFolderButtonsApart(fontScale = 2f)

    /**
     * App-Prüfung F1: „Ordner löschen“ war abgeschnitten („Ordner lös…“). Jetzt nie gekürzt; passt es nicht mit 48 dp
     * Abstand neben „Ordner teilen“, steht es in einer eigenen Zeile darunter.
     */
    private fun assertFolderButtonsApart(fontScale: Float) {
        show(fontScale)
        // Seit Suche und Filter oben in der Liste stehen (M3a), liegt der Ordner-Fuß bei großer Schrift weiter unten.
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Ordner löschen"))
        rule.onNodeWithText("Ordner löschen", useUnmergedTree = true).assertNotEllipsized()
        val share = rule.onNodeWithText("Ordner teilen").getBoundsInRoot()
        val delete = rule.onNodeWithText("Ordner löschen").getBoundsInRoot()
        val stacked = delete.top >= share.bottom
        // Review PR #20: auch untereinander 48 dp zwischen den Trefferflächen (1 dp Spielraum für Rundung).
        val gap = if (stacked) delete.top - share.bottom else delete.left - share.right
        assertTrue("Abstand „Ordner teilen“ → „Ordner löschen“ nur $gap", gap >= if (stacked) 47.dp else 48.dp)
    }

    /** Review PR #20: im leeren Ordner steht „Ordner löschen“ allein — rechts wie vorher, nicht nach links gesprungen. */
    @Test
    fun loneFolderDeleteStaysRight() {
        rule.setContent { LibraryScreen(listOf(FolderGroup(folder, emptyList(), emptyList())), emptyMap(), null, noActions()) }
        val delete = rule.onNodeWithText("Ordner löschen").getBoundsInRoot()
        val root = rule.onRoot().getBoundsInRoot()
        assertTrue("„Ordner löschen“ nicht rechtsbündig: $delete", delete.right > root.right * 0.8f)
    }
}

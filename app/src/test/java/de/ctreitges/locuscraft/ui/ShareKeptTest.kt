package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.FolderGroup
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.points.PointRules
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Abnahme F21: „Als welche Datei teilen?“ übersteht Drehen und Schriftwechsel, für dieselbe Tour, denselben Ordner und
 * denselben Punkt. Gibt es das Ding danach nicht mehr, geht der Dialog still zu. Im Planer: [PlannerShareKeptTest].
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareKeptTest {
    @get:Rule
    val rule = createComposeRule()

    private val restoring = StateRestorationTester(rule)
    private val shared = mutableListOf<Pair<ExportTarget, GeoFormat>>()
    private val images = mutableListOf<Long>()
    private val title get() = rule.onNodeWithText("Als welche Datei teilen?")

    private val runA = TrackEntity(id = 1, name = "Runde A", startedAtMillis = 0, folderId = 7)
    private val runB = TrackEntity(id = 2, name = "Runde B", startedAtMillis = 0, folderId = 7)
    private val loose = TrackEntity(id = 3, name = "Lose Tour", startedAtMillis = 0)
    private val eifel = FolderEntity(id = 7, name = "Eifel")
    private fun library(vararg inEifel: TrackEntity) =
        listOf(FolderGroup(eifel, inEifel.toList(), emptyList()), FolderGroup(null, listOf(loose), emptyList()))

    /** null = lädt noch, wie gleich nach dem Drehen. */
    private var groups by mutableStateOf<List<FolderGroup>?>(library(runA, runB))

    private fun showLibrary() {
        val actions = LibraryActions(
            onBack = {}, onFolderVisible = { _, _ -> }, onTrackVisible = { _, _ -> }, onPointVisible = { _, _ -> }, onShowTrack = {}, onEditPoint = {},
            onDeleteTrack = {}, onDeleteFolder = {}, onShare = { target, format -> shared += target to format }, onImportFile = {}, onShareImage = { images += it },
        )
        restoring.setContent { LibraryScreen(groups, emptyMap(), null, actions) }
    }

    private fun shareTrack(name: String) {
        showLibrary()
        tap(name)
        rule.onNodeWithContentDescription("Mehr").performClick()
        tap("Teilen")
        title.assertExists()
    }

    private fun shareFolder(name: String) {
        showLibrary()
        rule.onNodeWithContentDescription("Mehr zum Ordner $name").performClick()
        tap("Ordner teilen")
        title.assertExists()
    }

    private fun tap(text: String) = rule.onNodeWithText(text).performClick().also { rule.waitForIdle() }

    /** Drehen: Die Bibliothek ist erst leer und lädt dann [after]. */
    private fun rotate(after: List<FolderGroup>? = groups) {
        rule.runOnIdle { groups = null }
        restoring.emulateSavedInstanceStateRestore()
        title.assertExists()
        rule.runOnIdle { groups = after }
        rule.waitForIdle()
    }

    private fun assertClosedForGood() {
        title.assertDoesNotExist()
        rule.runOnIdle { groups = library(runA, runB) }
        rule.waitForIdle()
        title.assertDoesNotExist()
        assertTrue(shared.isEmpty() && images.isEmpty())
    }

    @Test
    fun trackStaysOpenAndSharesThatTrack() {
        shareTrack("Runde B")
        rotate()
        title.assertExists()
        tap("KML – für Google Earth")
        assertEquals(listOf(ExportTarget.Track(2) to GeoFormat.KML), shared)
        title.assertDoesNotExist()
    }

    @Test
    fun trackStillOffersItsImage() {
        shareTrack("Runde B")
        rotate()
        tap("Bild – Karte, Werte und Höhenprofil")
        assertEquals(listOf(2L), images)
    }

    @Test
    fun folderStaysOpenAndSharesThatFolder() {
        shareFolder("Eifel")
        rotate()
        tap("GPX – für Locus und die meisten Apps")
        assertEquals(listOf(ExportTarget.Folder(7, "Eifel") to GeoFormat.GPX), shared)
    }

    @Test
    fun tracksWithoutAFolderStayOpenToo() {
        shareFolder("Ohne Ordner")
        rotate()
        tap("KMZ – KML gepackt")
        assertEquals(listOf(ExportTarget.Folder(null, "Ohne Ordner") to GeoFormat.KMZ), shared)
    }

    @Test
    fun aMissingTrackClosesItSilently() {
        shareTrack("Runde B")
        rotate(after = library(runA))
        assertClosedForGood()
    }

    @Test
    fun aMissingFolderClosesItSilently() {
        shareFolder("Eifel")
        rotate(after = library().drop(1))
        assertClosedForGood()
    }

    @Test
    fun anEmptiedFolderClosesItSilently() {
        shareFolder("Eifel")
        rotate(after = library())
        assertClosedForGood()
    }

    private val lib = MemoryLibraryDao()

    /** Punkt-Formular mit seinen Entwürfen wie in MainOverlays; „Teilen“ kommt aus [pointShare]. */
    private fun sharePoint(): PointEntity {
        val bank = runBlocking { lib.point(lib.insertPoint(PointEntity(name = "Bank", lat = 50.3, lon = 6.9, symbol = "VIEW", note = "", createdAtMillis = 1)))!! }
        val edit = PointEdit(bank, isNew = false)
        restoring.setContent {
            val points by remember { lib.observePoints() }.collectAsState(initial = null)
            rememberPointFormDrafts(edit).SaveableStateProvider(edit.formKey) {
                PointEditScreen(
                    PointRules.form(edit.point, ""), isNew = false, coordinates = "50,3 6,9", folders = emptyList(), onSave = {}, onCancel = {}, onDelete = null,
                    onShare = pointShare(edit, points) { target, format -> shared += target to format },
                )
            }
        }
        rule.onNode(hasSetTextAction() and hasText("Bank")).performTextReplacement("Bank am See")
        rule.onNodeWithText("Teilen").performScrollTo().performClick()
        title.assertExists()
        return bank
    }

    @Test
    fun pointStaysOpenAndSharesWhatTheFormSays() {
        val bank = sharePoint()
        restoring.emulateSavedInstanceStateRestore()
        title.assertExists()
        tap("KML – für Google Earth")
        assertEquals(listOf(ExportTarget.Point(bank.copy(name = "Bank am See")) to GeoFormat.KML), shared)
        title.assertDoesNotExist()
    }

    @Test
    fun aMissingPointClosesItSilently() {
        val bank = sharePoint()
        runBlocking { lib.deletePoint(bank.id) }
        restoring.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        title.assertDoesNotExist()
        runBlocking { lib.insertPoint(bank) }
        rule.waitForIdle()
        title.assertDoesNotExist()
        assertTrue(shared.isEmpty())
    }
}

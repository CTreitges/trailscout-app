package de.ctreitges.locuscraft.ui

import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.backup.BackupLayout
import de.ctreitges.locuscraft.backup.BackupRunner
import de.ctreitges.locuscraft.backup.BuiltBackup
import de.ctreitges.locuscraft.backup.DocumentFolder
import de.ctreitges.locuscraft.backup.SaveFolder
import de.ctreitges.locuscraft.io.ImportActivity
import de.ctreitges.locuscraft.ui.components.assertFullyReadable
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.ui.settings.SettingsPage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/**
 * „Sicherung verschicken“ (Bedrohungsmodell S11) mit dem echten [BackupRunner] auf der echten Seite „Sicherung“: genau die eben
 * angelegte Datei, nur lesend, erst auf Tipp. Nachgebildet sind nur der Bau der ZIP und der Ordner.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackupSendTest {
    @get:Rule(order = 0) val tmp = TemporaryFolder()

    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()

    private val tree = Uri.parse("content://$AUTHORITY/tree/primary%3ADocuments")
    private val main = CoroutineScope(Dispatchers.Unconfined)

    /** Dateien im gewählten Ordner. [sizeKnown] = false: Cloud-Ordner, der keine Größe nennt. */
    private inner class Folder : SaveFolder {
        val files = linkedMapOf<String, ByteArray>()
        var sizeKnown = true
        var full = false

        private fun uri(name: String) = "$tree/document/primary%3ADocuments%2F$name"
        private fun bytes(id: String) = files[id] ?: throw FileNotFoundException(id)

        override fun create(name: String) = uri(name).also { files[it] = ByteArray(0) }
        override fun write(id: String, source: File) {
            if (full) throw IOException("voll")
            files[id] = source.readBytes()
        }
        override fun canRename(id: String) = true
        override fun rename(id: String, name: String) = uri(name).also { files[it] = files.remove(id)!! }
        override fun describe(id: String) = id.substringAfterLast("%2F") to bytes(id).size.toLong().takeIf { sizeKnown }
        override fun hasContent(id: String) = bytes(id).isNotEmpty()
        override fun delete(id: String) {
            files.remove(id)
        }

        val newest get() = files.keys.last()
    }

    private val folder = Folder()
    private var openFolder: (Uri) -> SaveFolder = { folder }
    private var built = 0

    private fun runner(io: CoroutineDispatcher = Dispatchers.Unconfined) = BackupRunner(
        rule.activity, main,
        build = {
            built++
            val file = File(tmp.newFolder(), "TrailScout-Sicherung-$built.zip").apply { writeBytes(ByteArray(100 + built)) }
            BuiltBackup(file, BackupLayout.Counts(11, 100, 4012, 6))
        },
        folderFor = { openFolder(it) },
        io = io,
    )

    /** Seite „Sicherung“, verdrahtet wie in `MainOverlays` (siehe [appWiresTheButtonToTheRunner]); die Ordnerwahl antwortet sofort mit [chosen]. */
    @Composable
    private fun Page(runner: BackupRunner, chosen: () -> Uri? = { tree }) = SettingsScreen(
        state = SettingsState(emptyList(), null, false, null, RoutingDataState(emptyList(), null, null), backup = runner.uiState()),
        actions = SettingsActions(
            onBack = {}, onSelectMap = {}, onAddMap = {}, routing = RoutingDataActions({}, {}, {}),
            onBackup = { runner.start(chosen()) },
            onSendBackup = { main.launch { runner.send(rule.activity::startActivity) } },
        ),
        startPage = SettingsPage.BACKUP,
    )

    private fun tap(text: String) {
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(text))
        rule.onNodeWithText(text).assertIsDisplayed().performClick()
        rule.waitForIdle()
    }

    private fun started(): Intent? = shadowOf(rule.activity).nextStartedActivity

    private fun Intent.target() = IntentCompat.getParcelableExtra(this, Intent.EXTRA_INTENT, Intent::class.java)!!
    private fun Intent.stream() = IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)

    /** Die eine Datei, die das Teilen-Blatt bekommt. */
    private fun sharedFile(): String {
        val chooser = started()
        assertNotNull("Kein Teilen-Blatt geöffnet", chooser)
        assertNull("Nur ein Blatt", started())
        return chooser!!.target().stream().toString()
    }

    private fun assertNoButton(why: String) {
        rule.onNodeWithText(SEND).assertDoesNotExist()
        rule.onNodeWithText(CONTENT).assertDoesNotExist()
        assertNull(why, started())
    }

    @Test
    fun onlyTheTapSharesExactlyTheNewFileReadOnly() {
        val runner = runner()
        rule.show(1f) { Page(runner) }
        tap(CREATE)
        rule.onNodeWithText(SAVED).assertIsDisplayed()
        assertNull("Nach dem Anlegen geht nichts von selbst hinaus", started())

        tap(SEND)
        val chooser = started()!!
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertFalse("Auch bei nur einem Ziel wählt der Nutzer", chooser.getBooleanExtra(Intent.EXTRA_AUTO_LAUNCH_SINGLE_CHOICE, true))
        @Suppress("DEPRECATION")
        val excluded = chooser.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS)?.toList()
        assertEquals("TrailScout ist nicht selbst Ziel", listOf(ComponentName(rule.activity, ImportActivity::class.java)), excluded)
        val send = chooser.target()
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("application/zip", send.type)
        assertNull("Kein Ziel vorgegeben", send.component ?: send.`package`)
        val file = Uri.parse(folder.newest)
        assertTrue("$file", folder.newest.endsWith("TrailScout-Sicherung-1.zip"))
        assertEquals(file, send.stream())
        val rights = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        for (intent in listOf(chooser, send)) {
            assertEquals("nur lesen", Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags and rights)
            assertEquals("nur diese Datei", listOf(file), intent.clipData!!.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } })
        }
        assertNull("Nur ein Blatt", started())
    }

    @Test
    fun theSentenceAboutTheContentStandsAboveTheButton() {
        val runner = runner()
        rule.show(1f) { Page(runner) }
        tap(CREATE)
        rule.onNodeWithText(CONTENT).assertIsDisplayed()
        val sentence = rule.onNodeWithText(CONTENT).getUnclippedBoundsInRoot()
        val button = rule.onNodeWithText(SEND).getUnclippedBoundsInRoot()
        assertTrue("$sentence über $button", sentence.bottom <= button.top)
    }

    @Test
    fun withoutABackupThereIsNoButton() {
        val runner = runner()
        var chosen: Uri? = null
        rule.show(1f) { Page(runner) { chosen } }
        assertNoButton("noch nichts angelegt")
        tap(CREATE)
        assertNoButton("Ordnerwahl abgebrochen")
        chosen = tree
        folder.full = true
        tap(CREATE)
        assertNoButton("nicht gespeichert")
        folder.full = false
        tap(CREATE)
        rule.onNodeWithText(SEND).assertExists()
        chosen = null
        tap(CREATE)
        assertNoButton("Die Meldung sagt „Keine Sicherung angelegt“, dann steht auch kein Knopf darunter")
    }

    @Test
    fun afterRotationTheButtonStillSendsTheSameFile() {
        val runner = runner()
        val restoration = StateRestorationTester(rule)
        restoration.setContent { Page(runner) }
        tap(CREATE)
        restoration.emulateSavedInstanceStateRestore()
        tap(SEND)
        assertEquals(folder.newest, sharedFile())
    }

    /**
     * Die Erlaubnis für den Ordner endet mit dem Bildschirm, der [BackupRunner] lebt mit dem Prozess weiter (Aufzeichnung läuft,
     * App aus der Übersicht gewischt und neu geöffnet). Die Datei ist dann noch da: kein Knopf statt „findet sie nicht mehr“.
     */
    @Test
    fun aNewScreenHasNoButtonInsteadOfAWrongMessage() {
        val runner = runner()
        rule.show(1f) { Page(runner) }
        tap(CREATE)
        runner.restoreState(Bundle()) // gedreht: derselbe Bildschirm, die Erlaubnis gilt weiter
        tap(SEND)
        assertEquals(folder.newest, sharedFile())

        openFolder = { throw SecurityException("Erlaubnis für den Ordner erloschen") }
        runner.restoreState(null)
        rule.waitForIdle()
        assertNoButton("neu geöffnet")
        rule.onNodeWithText(SAVED).assertIsDisplayed()
        rule.onNodeWithText(GONE).assertDoesNotExist()
    }

    @Test
    fun aSecondBackupReplacesTheFirst() {
        val runner = runner()
        rule.show(1f) { Page(runner) }
        tap(CREATE)
        tap(CREATE)
        tap(SEND)
        val file = sharedFile()
        assertTrue(file, file.endsWith("TrailScout-Sicherung-2.zip"))
        assertEquals(2, folder.files.size)
    }

    @Test
    fun aMissingEmptyOrChangedFileIsReportedInsteadOfShared() {
        val runner = runner()
        rule.show(1f) { Page(runner) }
        val damages = listOf<(String) -> Unit>(
            { folder.files.remove(it) }, // verschoben oder gelöscht
            { folder.files[it] = ByteArray(0) },
            { folder.files[it] = ByteArray(7) }, // eine andere Datei gleichen Namens
        )
        damages.forEachIndexed { i, damage ->
            tap(CREATE)
            damage(folder.newest)
            tap(SEND)
            rule.onNodeWithText(GONE).assertIsDisplayed()
            assertNoButton("Fall $i")
        }
    }

    @Test
    fun aFolderThatKnowsNoSizeSharesOnlyAReadableFile() {
        val runner = runner()
        folder.sizeKnown = false
        rule.show(1f) { Page(runner) }
        tap(CREATE)
        tap(SEND)
        assertEquals(folder.newest, sharedFile())
        folder.files[folder.newest] = ByteArray(0)
        tap(SEND)
        rule.onNodeWithText(GONE).assertIsDisplayed()
        assertNoButton("leere Datei")
    }

    /** Dieselbe Prüfung mit dem echten [DocumentFolder]: Der Anbieter von Android nennt eine verschobene Datei nicht mehr. */
    @Test
    fun theRealFolderFindsAndMissesTheFile() {
        val runner = runner()
        val provider = Documents(size = 101)
        ShadowContentResolver.registerProviderInternal(AUTHORITY, provider)
        rule.show(1f) { Page(runner) }
        tap(CREATE)
        openFolder = { DocumentFolder(rule.activity.contentResolver, it) }
        tap(SEND)
        assertEquals(folder.newest, sharedFile())
        assertEquals(folder.newest, provider.asked.toString())
        provider.size = null
        tap(SEND)
        rule.onNodeWithText(GONE).assertIsDisplayed()
        assertNoButton("verschoben")
    }

    @Test
    fun aSecondTapDuringTheCheckOpensNoSecondSheet() {
        val io = StandardTestDispatcher()
        val runner = runner(io)
        rule.show(1f) { Page(runner) }
        tap(CREATE)
        io.scheduler.advanceUntilIdle()
        rule.waitForIdle()
        tap(SEND)
        tap(SEND)
        assertNull("Erst prüfen, dann teilen", started())
        io.scheduler.advanceUntilIdle()
        rule.waitForIdle()
        assertEquals(folder.newest, sharedFile())
    }

    @Test
    fun aRefusedShareIsReportedAndCanBeRepeated() {
        val runner = runner()
        rule.show(1f) { Page(runner) }
        tap(CREATE)
        main.launch { runner.send { throw SecurityException("Freigabe abgelehnt") } }
        rule.waitForIdle()
        rule.onNodeWithText("Teilen fehlgeschlagen.").assertIsDisplayed()
        tap(SEND)
        assertEquals(folder.newest, sharedFile())
    }

    @Test
    @Config(qualifiers = "w923dp-h411dp-land")
    fun landscapeWithLargeTextShowsTheWholeButtonAtOnce() {
        val runner = runner()
        rule.show(2f) { Page(runner) }
        tap(CREATE)
        assertWhole(SEND)
        assertWhole(CONTENT)
        rule.onNodeWithText(SEND).assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText(SEND, useUnmergedTree = true).assertFullyReadable()
        rule.onNodeWithText(CONTENT).assertFullyReadable()

        folder.files.clear()
        rule.onNodeWithText(SEND).performClick()
        rule.waitForIdle()
        assertWhole(GONE)
    }

    /** Niedriges Fenster (kleines Handy quer): Hier passt nicht alles untereinander, die Seite muss selbst zum Knopf rollen. */
    @Test
    @Config(qualifiers = "w640dp-h320dp-land")
    fun aLowWindowRollsToTheWholeButton() {
        val runner = runner()
        rule.show(2f) { Page(runner) }
        tap(CREATE)
        assertWhole(SEND)
        assertWhole(CONTENT)
    }

    @Test
    fun uprightWithLargeTextShowsTheWholeButtonAtOnce() {
        val runner = runner()
        rule.show(2f) { Page(runner) }
        tap(CREATE)
        assertWhole(SEND)
        rule.onNodeWithText(SEND, useUnmergedTree = true).assertFullyReadable()
    }

    /** Ohne Rollen von Hand ganz im Bild: Der sichtbare Ausschnitt ist so hoch und breit wie das Element. */
    private fun assertWhole(text: String) {
        val node = rule.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode()
        assertEquals("„$text“ Höhe", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
        assertEquals("„$text“ Breite", node.size.width.toFloat(), node.boundsInRoot.width, 1f)
    }

    /** Die Verdrahtung selbst liegt in `MainOverlays`, das kein Test aufbaut; geteilt wird nur an dieser einen Stelle. */
    @Test
    fun appWiresTheButtonToTheRunner() {
        val main = File("src/main/java/de/ctreitges/locuscraft")
        val overlays = File(main, "MainOverlays.kt").readText()
        assertTrue("onSendBackup = { lifecycleScope.launch { backup.send(::startActivity) } }" in overlays)
        assertTrue("backup.uiState()" in overlays)
        assertTrue("neuer Bildschirm", "        backup.restoreState(savedInstanceState)\n" in File(main, "MainActivity.kt").readText())
        val users = main.walkTopDown().filter { it.extension == "kt" && "BackupSend.intent(" in it.readText() }.map { it.name }.toList()
        assertEquals(listOf("BackupRunner.kt"), users)
    }

    /** Dateianbieter von Android; [size] = null: Die Datei gibt es nicht (mehr), wie `DocumentsProvider.query` dann null liefert. */
    private class Documents(var size: Long?) : ContentProvider() {
        var asked: Uri? = null

        override fun onCreate() = true
        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor? {
            asked = uri
            val bytes = size ?: return null
            return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any>("TrailScout-Sicherung-1.zip", bytes)) }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    }

    private companion object {
        const val AUTHORITY = "de.ctreitges.locuscraft.test.documents"
        const val CREATE = "Sicherung anlegen"
        const val SAVED = "Sicherung gespeichert: TrailScout-Sicherung-1.zip · Tracks: 11 · Punkte: 4012"
        const val SEND = "Sicherung verschicken"
        const val CONTENT = "In der Datei stecken deine Touren, Punkte und Fotos."
        const val GONE = "TrailScout findet die Sicherung nicht mehr. Vielleicht wurde sie verschoben oder gelöscht. Lege eine neue an."
    }
}

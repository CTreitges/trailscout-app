package de.ctreitges.locuscraft

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.map.MapFiles
import de.ctreitges.locuscraft.map.MapImport
import de.ctreitges.locuscraft.map.MapImporter
import de.ctreitges.locuscraft.map.PmtilesFixture
import de.ctreitges.locuscraft.recording.RecordingRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Befunde aus dem /code-review von PR #11 (zweite Runde): geteilte Karte, Ordnerfeld, Weiterreichen, Ordnernamen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ReviewRoundTwoTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @get:Rule
    val tmp = TemporaryFolder()

    // Geteilte Karte ohne .pmtiles im Namen (Messenger: „karte“, „download.bin“, gar kein Name) wurde abgelehnt.
    @Test
    fun sharedMapWithoutExtensionIsImported() {
        assertEquals("karte.pmtiles", MapFiles.sharedMapName("karte"))
        assertEquals("download.bin.pmtiles", MapFiles.sharedMapName("download.bin"))
        assertEquals("eifel.pmtiles", MapFiles.sharedMapName("eifel.pmtiles"))
        assertEquals("Karte.pmtiles", MapFiles.sharedMapName(null))
        assertEquals("Karte.pmtiles", MapFiles.sharedMapName("  "))
        val result = MapImporter.importInto(tmp.root, MapFiles.sharedMapName("karte"), freeSpace = { Long.MAX_VALUE }) { PmtilesFixture.file().inputStream() }
        assertTrue("erwartet Ok, war $result", result is MapImport.Ok)
    }

    // Eingetippter Ordner sprang nach dem Drehen oder spätem Laden auf den Vorschlag zurück.
    @Test
    fun typedFolderSurvivesLateSuggestion() {
        assertEquals("Eifel 2026", RecordingRules.folderAfterSuggestion("Eifel 2026", edited = true, suggestion = "Wanderungen"))
        assertEquals("Wanderungen", RecordingRules.folderAfterSuggestion("Meine Tracks", edited = false, suggestion = "Wanderungen"))
    }

    // Jede App konnte über den Zusatz im Intent eine Karte unbemerkt übernehmen lassen; Neustart aus „Zuletzt verwendet“
    // übernahm sie erneut.
    @Test
    fun foreignIntentWithTheExtraIsIgnored() {
        val intent = Intent(context, MainActivity::class.java)
            .setData(Uri.parse("content://fremd/karte.pmtiles"))
            .putExtra("de.ctreitges.locuscraft.IMPORT_MAP", true)
        assertNull(AppIntents.sharedMapUri(intent))
    }

    @Test
    fun ownForwardIsTakenOnlyOnce() {
        val uri = Uri.parse("content://media/external/downloads/7")
        val intent = AppIntents.importMapIntent(context, uri)
        assertEquals(uri, AppIntents.sharedMapUri(intent))
        assertNull(AppIntents.sharedMapUri(intent))
    }

    @Test
    fun forwardCarriesReadGrantAndFileUrisAreIgnored() {
        val intent = AppIntents.importMapIntent(context, Uri.parse("content://media/external/downloads/8"))
        val needed = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        assertEquals(needed, intent.flags and needed)
        assertNull(AppIntents.sharedMapUri(AppIntents.importMapIntent(context, Uri.parse("file:///data/data/x/db"))))
    }

    // Hinweis „ausgeblendet“ muss dieselbe Regel nutzen wie die Datenbank (COLLATE NOCASE faltet nur A–Z).
    @Test
    fun hiddenFolderMatchesLikeTheDatabase() {
        val folders = listOf(FolderEntity(id = 1, name = "Ährtal", visible = false), FolderEntity(id = 2, name = "Eifel", visible = false))
        assertFalse(Library.isHiddenFolder("ährtal", folders))
        assertTrue(Library.isHiddenFolder("Ährtal", folders))
        assertTrue(Library.isHiddenFolder("EIFEL", folders))
    }
}

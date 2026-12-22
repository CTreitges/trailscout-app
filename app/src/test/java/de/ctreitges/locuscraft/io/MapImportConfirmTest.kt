package de.ctreitges.locuscraft.io

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.AppIntents
import de.ctreitges.locuscraft.MainActivity
import de.ctreitges.locuscraft.map.MapFileKind
import de.ctreitges.locuscraft.map.MapImport
import de.ctreitges.locuscraft.map.MapImportError
import de.ctreitges.locuscraft.map.MapImporter
import de.ctreitges.locuscraft.map.MapsforgeFixture
import de.ctreitges.locuscraft.map.PmtilesFixture
import de.ctreitges.locuscraft.ui.ImportState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream

/**
 * TS-SEC-01: Die exportierte ImportActivity reichte eine Kartendatei ohne Bildschirm und ohne Tipp an den Karten-Import
 * weiter — auch wenn der Intent von einer fremden App kam. Erwartet: erst die Rückfrage, der Import nur nach dem Tippen
 * und nur für das, was die Rückfrage gezeigt hat (der Import liest den fremden Anbieter ein zweites Mal).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapImportConfirmTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val uri = Uri.parse("content://fremde.app/karten/1")

    /** Der Weg hinter der Rückfrage: so ruft die Karte den Import für eine geteilte Datei auf (MapManager). */
    private fun sharedImport(): MapImport = runBlocking { MapImporter.import(context, uri, shared = true) }

    private fun serve(bytes: ByteArray) = shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }

    @After
    fun dropConfirmation() {
        MapImporter.takeConfirmed(uri.toString())
    }

    /** Startet die Activity wie eine fremde App und wartet, bis die Datei gelesen ist. */
    private fun open(intent: Intent, bytes: ByteArray): ImportActivity {
        serve(bytes)
        val activity = Robolectric.buildActivity(ImportActivity::class.java, intent.setClass(context, ImportActivity::class.java)).setup().get()
        // Gelesen wird auf Dispatchers.IO; das Ergebnis kommt über den Main-Looper zurück.
        val deadline = System.nanoTime() + 20_000_000_000L
        while (activity.state == ImportState.Reading && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        return activity
    }

    @Test
    fun mapFileFromAnotherAppIsNotImportedWithoutATap() {
        val activity = open(Intent(Intent.ACTION_VIEW, uri), PmtilesFixture.file())
        val state = activity.state
        assertTrue("Zustand: $state", state is ImportState.MapPreview)
        assertEquals(MapFileKind.PMTILES, (state as ImportState.MapPreview).preview.kind)
        assertNull("Karten-Import ohne Bestätigung gestartet", shadowOf(activity).nextStartedActivity)
        assertFalse(activity.isFinishing)
        // Auch der Import selbst nimmt eine geteilte Datei ohne die Bestätigung nicht an.
        assertEquals(MapImport.Failed(MapImportError.READ_FAILED), sharedImport())
        assertEquals(emptyList<String>(), MapImporter.mapsDir(context).list().orEmpty().toList())
    }

    @Test
    fun afterTheTapTheFileGoesToTheMapImportOnce() {
        val activity = open(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uri), PmtilesFixture.file())
        assertNull(shadowOf(activity).nextStartedActivity)
        activity.confirmMapImport()
        val started = shadowOf(activity).nextStartedActivity
        assertEquals(MainActivity::class.java.name, started.component?.className)
        assertEquals(uri, AppIntents.sharedMapUri(started))
        assertTrue(activity.isFinishing)
        assertNull(shadowOf(activity).nextStartedActivity)
        // Der Anbieter nennt hier keinen Namen: die Karte heißt wie in der Rückfrage angenommen. Die Bestätigung gilt einmal.
        assertEquals("Karte.pmtiles", (sharedImport() as MapImport.Ok).file.name)
        assertEquals(MapImport.Failed(MapImportError.READ_FAILED), sharedImport())
    }

    // Gezeigt wurde eine PMTiles-Karte; nach dem Tippen liefert derselbe Anbieter eine ZIP mit einer Teilkarte.
    @Test
    fun providerThatAnswersDifferentlyAfterTheTapImportsNothing() {
        val activity = open(Intent(Intent.ACTION_VIEW, uri), PmtilesFixture.file())
        activity.confirmMapImport()
        serve(MapsforgeFixture.zip("Germany-North_oam.osm.map" to MapsforgeFixture.file()))
        assertEquals(MapImport.Failed(MapImportError.READ_FAILED), sharedImport())
        assertEquals(emptyList<String>(), MapImporter.oamDir(context).list().orEmpty().toList())
        assertEquals(emptyList<String>(), MapImporter.mapsDir(context).list().orEmpty().toList())
    }

    // GPX zeigt die Vorschau der Tracks, keine Karten-Rückfrage: das Übernehmen einer Karte darf hier nichts starten.
    @Test
    fun withoutTheQuestionOnScreenNothingGoesToTheMapImport() {
        val gpx = GeoFixtures.write(GeoDocument(null, emptyList(), listOf(GeoWaypoint("P", 50.1, 6.9))), GeoFormat.GPX)
        val activity = open(Intent(Intent.ACTION_VIEW, uri), gpx)
        assertTrue("Zustand: ${activity.state}", activity.state is ImportState.Preview)
        activity.confirmMapImport()
        assertNull(shadowOf(activity).nextStartedActivity)
        assertFalse(activity.isFinishing)
    }
}

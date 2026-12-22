package de.ctreitges.locuscraft.io

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.AppDatabase
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Manche Apps nehmen „Teilen“ nur mit content:-URI in den Daten an; ohne sie war die eigene
 * Import-Seite der einzige Treffer und öffnete sich sofort. Teilen bietet daher zusätzlich eine Variante mit Daten-URI an
 * (Hauptweg bleibt ohne, damit übliche Ziele nicht wegfallen), nur mit Leserecht, und
 * schließt die eigene Import-Seite aus.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ShareIntentTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun shareCarriesDataUriStreamAndExcludesOwnImport() {
        val file = GeoExporter.writeFile(context.cacheDir, "Runde", GeoFormat.GPX, GeoDocument("x", emptyList(), listOf(GeoWaypoint("P", 1.0, 2.0))))
        val exporter = GeoExporter(context, AppDatabase.build(context, "share-test.db").libraryDao())
        val chooser = exporter.shareIntent(file, GeoFormat.GPX, "Teilen mit …")
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        val uri = send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.export", uri.authority)
        assertNull("Hauptweg ohne Daten-URI, damit keine üblichen Ziele wegfallen", send.data)
        assertEquals("application/gpx+xml", send.type)
        @Suppress("DEPRECATION")
        val alternate = chooser.getParcelableArrayExtra(Intent.EXTRA_ALTERNATE_INTENTS)!!.single() as Intent
        assertEquals(uri, alternate.data) // ohne Daten-URI bietet Android Locus nicht an
        assertEquals("application/gpx+xml", alternate.type)
        assertEquals(uri, alternate.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        for (i in listOf(send, alternate)) {
            assertEquals(Intent.ACTION_SEND, i.action)
            assertTrue(i.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertTrue(i.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION == 0)
        }
        @Suppress("DEPRECATION")
        val excluded = chooser.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS)!!
        assertArrayEquals(arrayOf(ComponentName(context, ImportActivity::class.java)), excluded)

        // Container-Befund M3c Teil 2: nur „Drucken“ nimmt dort Bilder an, Android sprang ohne Auswahl direkt hinein.
        // Bild-Teilen zeigt die Auswahl immer, als PNG, nur lesend. Im selben Test: FileProvider merkt sich seinen
        // Wurzelordner statisch, ein zweiter Robolectric-Test der Klasse sähe den Ordner des ersten.
        val png = java.io.File(GeoExporter.newShareDir(context.cacheDir), "Runde.png").apply { writeBytes(byteArrayOf(1)) }
        val image = exporter.imageShareIntent(png, "Teilen mit …")
        assertEquals(false, image.getBooleanExtra(Intent.EXTRA_AUTO_LAUNCH_SINGLE_CHOICE, true))
        val sendImage = image.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals("image/png", sendImage.type)
        assertEquals("content", sendImage.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.scheme)
        assertTrue(sendImage.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(sendImage.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION == 0)
        assertEquals(GeoExporter.exportDir(context.cacheDir).canonicalPath, png.parentFile!!.parentFile!!.canonicalPath)
    }
}

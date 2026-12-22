package de.ctreitges.locuscraft.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Exportdateien: sicherer Name, nur im Exportordner, alte Exporte weg (T4, T14). */
class ExportFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val doc = GeoDocument("x", emptyList(), listOf(GeoWaypoint("P", 1.0, 2.0)))

    @Test
    fun fileNameIsSafe() {
        assertEquals("Nuerburg-Runde_2.gpx", GeoLibrary.fileName("Nürburg-Runde 2", GeoFormat.GPX))
        assertEquals("etc_passwd.kml", GeoLibrary.fileName("../../etc/passwd", GeoFormat.KML))
        assertEquals("export.kmz", GeoLibrary.fileName("   ", GeoFormat.KMZ))
        assertEquals("export.gpx", GeoLibrary.fileName("😀", GeoFormat.GPX))
        assertEquals(60 + 4, GeoLibrary.fileName("a".repeat(500), GeoFormat.GPX).length)
    }

    @Test
    fun exportGoesToExportDirOnly() {
        val cache = tmp.newFolder("cache")
        val file = GeoExporter.writeFile(cache, "../../böse/../name", GeoFormat.KML, doc)
        val exportDir = GeoExporter.exportDir(cache).canonicalFile
        assertTrue("$file liegt nicht im Exportordner", file.canonicalPath.startsWith(exportDir.path + File.separator))
        assertEquals("boese_name.kml", file.name)
        assertEquals(listOf("export"), cache.list()!!.toList())
        assertTrue(file.length() > 0)
    }

    /** Review Teil 5: ein zweiter Export darf die Datei eines eben geteilten nicht löschen (Ziel-App liest evtl. noch). */
    @Test
    fun secondExportKeepsTheFirstFile() {
        val cache = tmp.newFolder("cache")
        val first = GeoExporter.writeFile(cache, "Track A", GeoFormat.GPX, doc)
        val second = GeoExporter.writeFile(cache, "Track A", GeoFormat.GPX, doc)
        assertTrue("erster Export gelöscht", first.exists())
        assertTrue(second.exists())
        assertFalse(first.canonicalPath == second.canonicalPath)
    }
}

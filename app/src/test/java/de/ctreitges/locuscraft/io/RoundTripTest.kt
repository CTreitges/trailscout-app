package de.ctreitges.locuscraft.io

import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.GeoFixtures.ok
import de.ctreitges.locuscraft.io.GeoFixtures.write
import de.ctreitges.locuscraft.library.TrackActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Schreiben → Lesen → gleich, für GPX, KML und KMZ (G1 Rundreise). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RoundTripTest {
    private val doc = GeoDocument(
        name = "Eifel 2026",
        tracks = listOf(
            GeoTrack(
                name = "Nürburg-Runde",
                description = "zwei Abschnitte\nmit Pause",
                activity = TrackActivity.WALK,
                segments = listOf(
                    listOf(
                        GeoPosition(50.3420001, 6.9510002, 1_780_000_000_123, 512.5),
                        GeoPosition(50.3430001, 6.9520002, 1_780_000_010_000, null),
                    ),
                    listOf(
                        GeoPosition(50.3440001, 6.9530002, 1_780_000_100_000, 515.0),
                        GeoPosition(50.3450001, 6.9540002, null, 516.0),
                        GeoPosition(-33.8688197, 151.2092955, 1_780_000_200_000, -3.0),
                    ),
                ),
            ),
            GeoTrack("Rad", "", TrackActivity.BIKE, listOf(listOf(GeoPosition(50.0, 7.0), GeoPosition(50.1, 7.1)))),
        ),
        waypoints = listOf(
            GeoWaypoint("Quelle", 50.3401234, 6.9512345, null, "kaltes Wasser", "WATER"),
            GeoWaypoint("Aussicht", 50.35, 6.96, 600.0, "", "VIEW"),
        ),
    )

    @Test
    fun gpxRoundTripKeepsEverything() {
        val back = ok(write(doc, GeoFormat.GPX))
        assertEquals(GeoFormat.GPX, back.format)
        assertEquals(doc, back.document)
    }

    /** KML kennt keine Zeiten, Symbole und Aktivität; alles andere bleibt gleich. */
    private fun kmlView(d: GeoDocument) = d.copy(
        tracks = d.tracks.map { t -> t.copy(activity = null, segments = t.segments.map { s -> s.map { it.copy(timeMillis = null) } }) },
        waypoints = d.waypoints.map { it.copy(symbol = null) },
    )

    @Test
    fun kmlRoundTripKeepsWhatKmlCarries() {
        val back = ok(write(doc, GeoFormat.KML))
        assertEquals(GeoFormat.KML, back.format)
        assertEquals(kmlView(doc), back.document)
    }

    @Test
    fun kmzRoundTripKeepsWhatKmlCarries() {
        val bytes = write(doc, GeoFormat.KMZ)
        assertTrue(bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte())
        val back = ok(bytes)
        assertEquals(GeoFormat.KMZ, back.format)
        assertEquals(kmlView(doc), back.document)
    }

    @Test
    fun specialCharactersSurvive() {
        val tricky = "A & B <c> \"d\" 'e' \u0001\u0008 ü 😀 ]]> &amp;"
        val d = GeoDocument(tricky, emptyList(), listOf(GeoWaypoint(tricky, 1.0, 2.0, null, tricky, null)))
        val expected = "A & B <c> \"d\" 'e'  ü 😀 ]]> &amp;" // Steuerzeichen entfernt, Rest unverändert
        for (format in GeoFormat.entries) {
            val back = ok(write(d, format)).document
            assertEquals(format.name, expected, back.name)
            assertEquals(format.name, expected, back.waypoints.single().name)
            assertEquals(format.name, expected, back.waypoints.single().note)
        }
    }

    /** Foto-Punkt (F25): GPX trägt das Foto als Verweis (GPX-1.1-Reihenfolge desc → link → sym), Einlesen bleibt heil. */
    @Test
    fun gpxCarriesPhotoAsReference() {
        val photo = "pt-0123456789abcdef0123456789abcdef.jpg"
        val d = GeoDocument(null, emptyList(), listOf(GeoWaypoint("Burg", 50.3, 6.9, null, "alt", "VIEW", photo)))
        val text = write(d, GeoFormat.GPX).toString(Charsets.UTF_8)
        assertTrue(text, text.contains("<desc>alt</desc><link href=\"$photo\"><text>Foto</text><type>image/jpeg</type></link><sym>VIEW</sym>"))
        val back = ok(write(d, GeoFormat.GPX)).document.waypoints.single()
        assertEquals("Burg", back.name)
        assertEquals("VIEW", back.symbol)
        // Ohne Foto kein link
        val plain = write(GeoDocument(null, emptyList(), listOf(GeoWaypoint("Bank", 50.3, 6.9))), GeoFormat.GPX).toString(Charsets.UTF_8)
        assertTrue(plain, !plain.contains("<link"))
    }

    /** Review PR #33: Teilen trägt keinen Foto-Verweis (Foto kommt nicht mit), die Sicherung schon (Pfad in der ZIP). */
    @Test
    fun photoLinkOnlyWhenAsked() {
        val point = de.ctreitges.locuscraft.library.PointEntity(
            name = "Burg", lat = 50.3, lon = 6.9, symbol = "VIEW", createdAtMillis = 1, photo = "pt-0123456789abcdef0123456789abcdef.jpg",
        )
        assertEquals(null, GeoLibrary.document("x", emptyList(), listOf(point)).waypoints.single().photo)
        assertEquals(
            "../../photos/pt-0123456789abcdef0123456789abcdef.jpg",
            GeoLibrary.document("x", emptyList(), listOf(point), de.ctreitges.locuscraft.backup.BackupLayout::photoLink).waypoints.single().photo,
        )
    }

    @Test
    fun kmlDropsSegmentsWithOnePoint() {
        val d = GeoDocument(null, listOf(GeoTrack("t", "", null, listOf(listOf(GeoPosition(1.0, 2.0)), listOf(GeoPosition(1.0, 2.0), GeoPosition(1.1, 2.1))))), emptyList())
        assertEquals(1, ok(write(d, GeoFormat.KML)).document.tracks.single().segments.size)
        assertEquals(2, ok(write(d, GeoFormat.GPX)).document.tracks.single().segments.size)
    }
}

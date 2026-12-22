package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Linie für Mapsforge (Teil 3): Stücke mit Rechteck, Ausdünnen je Zoomstufe. */
class LineShapeTest {
    private fun line(n: Int, step: Double = 1e-4) = (0 until n).map { GeoPoint(50.0 + it * step, 7.0 + it * step) }

    @Test
    fun thinKeepsEndsAndDropsClosePoints() {
        val xy = doubleArrayOf(0.0, 0.0, 0.1, 0.0, 0.2, 0.0, 1.0, 0.0, 1.05, 0.0, 2.0, 0.0)
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 1.0, 0.0, 2.0, 0.0), LineShape.thin(xy, 0.5), 0.0)
        assertArrayEquals(xy, LineShape.thin(xy, 0.0), 0.0)
        // Letzter Punkt bleibt, auch wenn er nah am zuletzt behaltenen liegt.
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 0.1, 0.0), LineShape.thin(doubleArrayOf(0.0, 0.0, 0.1, 0.0), 5.0), 0.0)
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 0.2, 0.0), LineShape.thin(doubleArrayOf(0.0, 0.0, 0.1, 0.0, 0.2, 0.0), 5.0), 0.0)
    }

    @Test
    fun piecesShareEndpointsAndCoverTheLine() {
        val n = LineShape.PIECE_POINTS * 2 + 10
        val shape = LineShape.of(listOf(line(n)))
        assertEquals(3, shape.pieces.size)
        for (i in 0 until shape.pieces.size - 1) {
            val a = shape.pieces[i].xy
            val b = shape.pieces[i + 1].xy
            assertEquals(a[a.size - 2], b[0], 0.0)
            assertEquals(a[a.size - 1], b[1], 0.0)
        }
        assertEquals(n + shape.pieces.size - 1, shape.pointCount)
        val first = shape.pieces.first()
        assertEquals(WebMercator.x(7.0), first.minX, 0.0)
        assertEquals(WebMercator.y(50.0), first.maxY, 0.0) // Süden = größeres y
    }

    @Test
    fun sectionsWithOnePointAreDropped() {
        val shape = LineShape.of(listOf(line(1), line(3), emptyList(), line(2)))
        assertEquals(2, shape.pieces.size)
        assertEquals(5, shape.pointCount)
        assertTrue(LineShape.of(emptyList()).pieces.isEmpty())
    }

    @Test
    fun thinningPerZoomIsRememberedAndSkippedWhenUseless() {
        val piece = LineShape.of(listOf(line(LineShape.PIECE_POINTS))).pieces.single()
        // 1e-4° ≈ 11 m Abstand: bei Zoom 5 (Welt 8192 px) weit unter 1 px → stark ausgedünnt; bei Zoom 18 nicht.
        val low = piece.at(5, 256.0 * (1 shl 5))
        assertTrue(low.size < piece.xy.size / 10)
        assertSame(low, piece.at(5, 256.0 * (1 shl 5)))
        assertSame(piece.xy, piece.at(18, 256.0 * (1 shl 18)))
        assertSame(piece.xy, piece.at(99, 1.0)) // unbekannte Zoomstufe: ungekürzt
    }

    /** Nur Segmente im Bild kommen in den Pfad (O3: lange Bahnen größtenteils außerhalb). */
    @Test
    fun segmentIntersectsChecksTheSegmentBox() {
        fun hit(x0: Double, y0: Double, x1: Double, y1: Double) = LineShape.segmentIntersects(x0, y0, x1, y1, 0.4, 0.4, 0.6, 0.6)
        assertTrue(hit(0.5, 0.0, 0.5, 1.0)) // senkrecht durchs Bild, beide Enden außerhalb
        assertTrue(hit(0.45, 0.45, 0.46, 0.46)) // ganz innen
        assertTrue(hit(0.6, 0.6, 0.9, 0.9)) // berührt die Ecke
        assertFalse(hit(0.0, 0.0, 0.3, 0.39)) // links oben daneben
        assertFalse(hit(0.61, 0.0, 0.7, 1.0)) // rechts vorbei
        assertTrue(hit(0.7, 0.45, 0.3, 0.45)) // Richtung egal
    }

    @Test
    fun intersectsUsesTheBoundingBox() {
        val piece = LineShape.Piece(doubleArrayOf(0.2, 0.3, 0.4, 0.5))
        assertTrue(piece.intersects(0.35, 0.45, 0.9, 0.9))
        assertTrue(piece.intersects(0.0, 0.0, 0.2, 0.3)) // Ecke berührt
        assertFalse(piece.intersects(0.41, 0.0, 0.9, 0.9))
        assertFalse(piece.intersects(0.0, 0.51, 0.9, 0.9))
    }

    /** Teil 5: Datei-Cache der Mapsforge-Linien — Bytes ergeben dieselbe Linie, Kaputtes ergibt null statt Absturz. */
    @Test
    fun bytesRoundTripKeepsEveryPiece() {
        val shape = LineShape.of(listOf(line(600), line(3, 1e-3)))
        val back = LineShape.fromBytes(shape.toBytes())!!
        assertEquals(shape.pieces.size, back.pieces.size)
        shape.pieces.zip(back.pieces).forEach { (a, b) -> assertArrayEquals(a.xy, b.xy, 0.0) }
        assertEquals(0, LineShape.fromBytes(LineShape.EMPTY.toBytes())!!.pieces.size)
    }

    @Test
    fun brokenBytesGiveNull() {
        val bytes = LineShape.of(listOf(line(10))).toBytes()
        assertNull(LineShape.fromBytes(ByteArray(0)))
        assertNull(LineShape.fromBytes(bytes.copyOf(bytes.size - 3))) // abgeschnitten
        assertNull(LineShape.fromBytes(bytes + 0))                      // Rest dahinter
        assertNull(LineShape.fromBytes(bytes.copyOf().also { it[3] = 9 })) // andere Fassung
        // Riesige Stückzahl in einer kleinen Datei: null, ohne Speicher für Milliarden Stücke zu reservieren.
        assertNull(LineShape.fromBytes(bytes.copyOf().also { it[4] = 0x7f }))
    }
}

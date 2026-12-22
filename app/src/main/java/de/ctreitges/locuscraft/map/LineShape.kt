package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import java.nio.ByteBuffer

/**
 * Linie für Kartenmotoren, die selbst zeichnen (Mapsforge): Weltkoordinaten (0…1, [WebMercator]) in Stücken mit
 * eigenem Rechteck, damit beim Zeichnen nur Stücke im Bild angefasst werden, und je Zoomstufe ausgedünnt (Punkte unter
 * [THIN_PX] Bildpunkten Abstand fallen weg). Bei 100 000 Trackpunkten (Mengentest) zählt beides.
 * Ausdünnen merkt sich je Stück und Zoomstufe das Ergebnis; nur aus einem Zeichen-Thread benutzen.
 */
class LineShape private constructor(val pieces: List<Piece>) {
    /** Ein Stück der Linie: xy = x0, y0, x1, y1 … (Weltkoordinaten) und sein umschließendes Rechteck. */
    class Piece(val xy: DoubleArray) {
        val minX: Double
        val minY: Double
        val maxX: Double
        val maxY: Double

        init {
            var x0 = Double.MAX_VALUE
            var y0 = Double.MAX_VALUE
            var x1 = -Double.MAX_VALUE
            var y1 = -Double.MAX_VALUE
            for (i in xy.indices step 2) {
                x0 = minOf(x0, xy[i]); x1 = maxOf(x1, xy[i])
                y0 = minOf(y0, xy[i + 1]); y1 = maxOf(y1, xy[i + 1])
            }
            minX = x0; minY = y0; maxX = x1; maxY = y1
        }

        private val byZoom = arrayOfNulls<DoubleArray>(MAX_ZOOM + 1)

        /** Ausgedünnte Punkte für Zoomstufe [zoom] (Weltgröße [mapSizePx] Bildpunkte). */
        fun at(zoom: Int, mapSizePx: Double): DoubleArray {
            if (zoom !in byZoom.indices) return xy
            byZoom[zoom]?.let { return it }
            val thinned = thin(xy, THIN_PX / mapSizePx)
            // Kaum ausgedünnt (hohe Zoomstufen): keine Kopie halten.
            val kept = if (thinned.size >= xy.size * KEEP_SHARE) xy else thinned
            byZoom[zoom] = kept
            return kept
        }

        fun intersects(minX: Double, minY: Double, maxX: Double, maxY: Double): Boolean =
            this.maxX >= minX && this.minX <= maxX && this.maxY >= minY && this.minY <= maxY
    }

    companion object {
        /** Punkte je Stück; benachbarte Stücke teilen sich einen Punkt, die Linie bleibt geschlossen. */
        const val PIECE_POINTS = 256
        const val THIN_PX = 1.0
        private const val KEEP_SHARE = 0.8
        private const val MAX_ZOOM = 22
        private const val FORMAT = 1
        private const val MIN_PIECE_BYTES = 4 + 4 * 8 // Länge + zwei Punkte

        val EMPTY = LineShape(emptyList())

        /** Linienzüge [lines] (Abschnitte); Züge mit weniger als zwei Punkten fallen weg wie bei MapLibre. */
        fun of(lines: List<List<GeoPoint>>): LineShape {
            val pieces = ArrayList<Piece>()
            for (line in lines) {
                if (line.size < 2) continue
                var start = 0
                while (start < line.size - 1) {
                    val end = minOf(start + PIECE_POINTS, line.size) // exklusiv
                    val xy = DoubleArray((end - start) * 2)
                    for (i in start until end) {
                        xy[(i - start) * 2] = WebMercator.x(line[i].lon)
                        xy[(i - start) * 2 + 1] = WebMercator.y(line[i].lat)
                    }
                    pieces += Piece(xy)
                    start = end - 1
                }
            }
            return LineShape(pieces)
        }

        /** Schneidet das Rechteck um das Segment (x0, y0)–(x1, y1) das Rechteck [minX]…[maxX] × [minY]…[maxY]? */
        fun segmentIntersects(
            x0: Double, y0: Double, x1: Double, y1: Double,
            minX: Double, minY: Double, maxX: Double, maxY: Double,
        ): Boolean = maxOf(x0, x1) >= minX && minOf(x0, x1) <= maxX && maxOf(y0, y1) >= minY && minOf(y0, y1) <= maxY

        /**
         * Radial ausdünnen: ein Punkt bleibt, wenn er mindestens [minDist] (Weltkoordinaten) vom zuletzt behaltenen
         * entfernt liegt; erster und letzter Punkt bleiben immer.
         */
        fun thin(xy: DoubleArray, minDist: Double): DoubleArray {
            val n = xy.size / 2
            if (n <= 2) return xy
            val out = DoubleArray(xy.size)
            out[0] = xy[0]; out[1] = xy[1]
            var size = 1
            var lastX = xy[0]
            var lastY = xy[1]
            val min2 = minDist * minDist
            for (i in 1 until n - 1) {
                val x = xy[i * 2]
                val y = xy[i * 2 + 1]
                val dx = x - lastX
                val dy = y - lastY
                if (dx * dx + dy * dy >= min2) {
                    out[size * 2] = x; out[size * 2 + 1] = y
                    size++
                    lastX = x; lastY = y
                }
            }
            out[size * 2] = xy[xy.size - 2]; out[size * 2 + 1] = xy[xy.size - 1]
            size++
            return out.copyOf(size * 2)
        }

        /** Gegenstück zu [toBytes]; null bei anderer Fassung oder kaputter Datei (dann liest die App die Punkte neu). */
        fun fromBytes(bytes: ByteArray): LineShape? {
            val buf = ByteBuffer.wrap(bytes)
            if (buf.remaining() < 8 || buf.getInt() != FORMAT) return null
            val count = buf.getInt()
            if (count < 0 || count > buf.remaining() / MIN_PIECE_BYTES) return null // kaputte Zahl: nicht Platz für Milliarden reservieren
            val pieces = List(count) {
                if (buf.remaining() < 4) return null
                val size = buf.getInt()
                if (size < 4 || size % 2 != 0 || buf.remaining() < size * 8L) return null
                val xy = DoubleArray(size)
                buf.asDoubleBuffer().get(xy)
                buf.position(buf.position() + size * 8)
                Piece(xy)
            }
            return if (buf.hasRemaining()) null else LineShape(pieces)
        }
    }

    /** Zahl der Punkte über alle Stücke (geteilte Punkte doppelt; Test und Messzeile). */
    val pointCount: Int get() = pieces.sumOf { it.xy.size / 2 }

    /** Als Bytes für den Datei-Cache ([TrackLineFiles]): Fassung, Zahl der Stücke, je Stück Länge und Koordinaten. */
    fun toBytes(): ByteArray {
        val buf = ByteBuffer.allocate(8 + pieces.sumOf { 4 + it.xy.size * 8 })
        buf.putInt(FORMAT).putInt(pieces.size)
        for (piece in pieces) {
            buf.putInt(piece.xy.size)
            buf.asDoubleBuffer().put(piece.xy)
            buf.position(buf.position() + piece.xy.size * 8)
        }
        return buf.array()
    }
}

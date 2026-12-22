package de.ctreitges.locuscraft.map

import kotlin.math.floor

/**
 * Schon gesetzte Beschriftungen (Rechtecke in Bildschirm-Bildpunkten) für selbst zeichnende Kartenmotoren: eine neue
 * Beschriftung, die eine gesetzte schneidet, entfällt (wie MapLibre `text-allow-overlap` aus, `text-optional`). Ein
 * grobes Raster sorgt dafür, dass nur Rechtecke derselben Zellen verglichen werden.
 */
class LabelGrid(private val cellPx: Double = 128.0) {
    private val cells = HashMap<Long, MutableList<DoubleArray>>()

    /** Nimmt das Rechteck auf, wenn es keine gesetzte Beschriftung schneidet; false = überschneidet sich (entfällt). */
    fun add(left: Double, top: Double, right: Double, bottom: Double): Boolean {
        val x0 = floor(left / cellPx).toInt()
        val x1 = floor(right / cellPx).toInt()
        val y0 = floor(top / cellPx).toInt()
        val y1 = floor(bottom / cellPx).toInt()
        for (x in x0..x1) for (y in y0..y1) {
            if (cells[key(x, y)]?.any { it[0] < right && left < it[2] && it[1] < bottom && top < it[3] } == true) return false
        }
        val box = doubleArrayOf(left, top, right, bottom)
        for (x in x0..x1) for (y in y0..y1) cells.getOrPut(key(x, y)) { ArrayList(2) } += box
        return true
    }

    private fun key(x: Int, y: Int) = (x.toLong() shl 32) xor (y.toLong() and 0xffffffffL)
}

/**
 * Fast deckungsgleiche Symbole nur einmal zeichnen: je Rasterzelle ([cell] in Weltkoordinaten, z. B. ein Viertel
 * Symbol bei der Zoomstufe) bleibt der letzte Punkt der Liste, also der neueste: Wer gerade einen gesetzt hat, sucht ihn.
 * Das Raster hängt an der Welt, nicht am Bildschirm — beim Schwenken wechselt das gezeichnete Symbol nicht, und das
 * Ergebnis gilt für die ganze Zoomstufe.
 */
object IconCells {
    /** Indizes der Punkte ([xs], [ys] Weltkoordinaten 0…1), die gezeichnet werden, aufsteigend. */
    fun lastPerCell(xs: DoubleArray, ys: DoubleArray, cell: Double): IntArray {
        val taken = HashSet<Long>()
        val out = IntArray(xs.size)
        var from = xs.size
        for (i in xs.indices.reversed()) {
            val key = (floor(xs[i] / cell).toLong() shl 32) xor (floor(ys[i] / cell).toLong() and 0xffffffffL)
            if (taken.add(key)) out[--from] = i
        }
        return out.copyOfRange(from, xs.size)
    }
}

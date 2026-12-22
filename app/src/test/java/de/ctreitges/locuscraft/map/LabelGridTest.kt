package de.ctreitges.locuscraft.map

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Namenskollision und Symbol-Zellen der Mapsforge-Punkte (Teil 3, /code-review PR #41). */
class LabelGridTest {
    @Test
    fun overlappingLabelIsDroppedTouchingOneIsKept() {
        val grid = LabelGrid()
        assertTrue(grid.add(0.0, 0.0, 100.0, 20.0))
        assertFalse(grid.add(90.0, 10.0, 190.0, 30.0)) // schneidet
        assertTrue(grid.add(100.0, 0.0, 200.0, 20.0)) // berührt nur die Kante
        assertTrue(grid.add(0.0, 20.0, 100.0, 40.0))
    }

    @Test
    fun overlapAcrossCellsAndNegativeCoordinatesIsFound() {
        val grid = LabelGrid(cellPx = 50.0)
        assertTrue(grid.add(-120.0, -10.0, 120.0, 10.0)) // über fünf Zellen
        assertFalse(grid.add(-5.0, 5.0, 5.0, 15.0))
        assertFalse(grid.add(110.0, -30.0, 160.0, -5.0))
        assertTrue(grid.add(-120.0, 10.0, 120.0, 30.0))
    }

    @Test
    fun firstPointPerCellIsKeptInListOrder() {
        val cell = 0.01
        val xs = doubleArrayOf(0.101, 0.102, 0.205, 0.109, 0.111, -0.001)
        val ys = doubleArrayOf(0.501, 0.508, 0.501, 0.505, 0.505, 0.505)
        // 0 und 1 und 3 in Zelle (10, 50); 4 liegt in (11, 50); 5 links der Null in (−1, 50).
        assertArrayEquals(intArrayOf(0, 2, 4, 5), IconCells.firstPerCell(xs, ys, cell))
        assertArrayEquals(IntArray(0), IconCells.firstPerCell(DoubleArray(0), DoubleArray(0), cell))
    }

    @Test
    fun cellsDoNotDependOnPanning() {
        // Gleiche Weltkoordinaten → gleiche Auswahl, egal welcher Ausschnitt gerade gezeichnet wird.
        val xs = DoubleArray(400) { 0.3 + (it % 20) * 1e-5 }
        val ys = DoubleArray(400) { 0.4 + (it / 20) * 1e-5 }
        val a = IconCells.firstPerCell(xs, ys, 4e-5)
        assertArrayEquals(a, IconCells.firstPerCell(xs.copyOf(), ys.copyOf(), 4e-5))
        assertTrue(a.size in 2 until 400)
    }
}

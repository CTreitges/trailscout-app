package de.ctreitges.locuscraft.map.mapsforge

import android.util.Log
import de.ctreitges.locuscraft.BuildConfig
import org.mapsforge.core.graphics.Canvas
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rotation
import org.mapsforge.map.layer.Layer

/**
 * Messung „Bildzeit“ für den Mengentest (Goal 2026-12-08-trailscout-mapsforge, O3), nur im Debug-Build: Dauer eines
 * Zeichendurchgangs von Mapsforge über alle Ebenen (Grundkarte aus dem Kachel-Cache, eigene Ebenen). [start] liegt
 * ganz unten, [afterMap] direkt über der Grundkarte, [end] über den eigenen Ebenen. Je [BATCH] Bilder zwei Logzeilen
 * (Tag TsFrame): „Bildzeit ms: …“ (ganzes Bild) und „Ebenen ms: …“ (davon die eigenen Ebenen).
 */
internal class FrameTimer {
    private var startNs = 0L
    private var mapNs = 0L
    private val total = IntArray(BATCH)
    private val overlays = IntArray(BATCH)
    private var count = 0

    val start: Layer = marker { startNs = it }
    val afterMap: Layer = marker { mapNs = it }

    val end: Layer = marker { now ->
        if (!BuildConfig.DEBUG || startNs == 0L || mapNs == 0L) return@marker
        total[count] = ((now - startNs) / 1_000_000).toInt()
        overlays[count] = ((now - mapNs) / 1_000_000).toInt()
        if (++count == BATCH) {
            Log.i(TAG, "Bildzeit ms: ${total.joinToString(" ")}")
            Log.i(TAG, "Ebenen ms: ${overlays.joinToString(" ")}")
            count = 0
        }
    }

    /** Ebene ohne Zeichnung, die beim Zeichnen die Zeit meldet (im Zeichen-Thread von Mapsforge). */
    private fun marker(onDraw: (Long) -> Unit): Layer = object : Layer() {
        override fun draw(boundingBox: BoundingBox, zoomLevel: Byte, canvas: Canvas, topLeftPoint: Point, rotation: Rotation?) {
            onDraw(System.nanoTime())
        }
    }

    private companion object {
        const val TAG = "TsFrame"
        const val BATCH = 20
    }
}

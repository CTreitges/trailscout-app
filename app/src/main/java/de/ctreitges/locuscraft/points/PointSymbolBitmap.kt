package de.ctreitges.locuscraft.points

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.content.ContextCompat
import de.ctreitges.locuscraft.R

/** Symbol eines Punkts auf der Karte als Bild, für beide Kartenmotoren (MapLibre und Mapsforge) gleich. */
object PointSymbolBitmap {
    /**
     * Kreis in ts_primaryContainer mit weißem Rand (hebt sich auch auf dunkelgrünen Waldflächen ab), darin das
     * Symbol in ts_onPrimaryContainer; Kontraste prüft PaletteContrastTest („Punkt-Symbol“).
     */
    fun draw(context: Context, symbol: PointSymbol, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val r = sizePx / 2f
        val stroke = sizePx * 0.07f
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.ts_primaryContainer) }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = stroke
        }
        canvas.drawCircle(r, r, r - stroke, fill)
        canvas.drawCircle(r, r, r - stroke, border)
        val icon = requireNotNull(ContextCompat.getDrawable(context, symbol.icon)).mutate()
        icon.setTint(ContextCompat.getColor(context, R.color.ts_onPrimaryContainer))
        val inset = (sizePx * 0.22f).toInt()
        icon.setBounds(inset, inset, sizePx - inset, sizePx - inset)
        icon.draw(canvas)
        return bitmap
    }
}

package de.ctreitges.locuscraft.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.Log
import androidx.core.content.ContextCompat
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackKind
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.map.MapImage
import de.ctreitges.locuscraft.map.MapKind
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.share.ImageBox
import de.ctreitges.locuscraft.share.ImagePoint
import de.ctreitges.locuscraft.share.PngChunks
import de.ctreitges.locuscraft.share.TrackImage
import de.ctreitges.locuscraft.track.Elevation
import de.ctreitges.locuscraft.track.ElevationProfile
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.Measure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** Fertiges Bild zum Teilen; [withProfile] false = Track ohne Höhen (Bild ohne Profil, Vorschau mit Hinweis). */
data class TrackImageFile(val file: File, val withProfile: Boolean)

/**
 * „Track als Bild teilen“ (F35): Kartenausschnitt der aktiven Offline-Karte ([mapImage], vom Kartenmotor) mit der Linie, darunter
 * Distanz, Dauer, Auf-/Abstieg und das Höhenprofil, als PNG in `cache/export/` (per FileProvider freigegeben). Das PNG
 * trägt keine Metadaten ([PngChunks.withoutMetadata]), also auch keine Ortsdaten außer dem sichtbaren Bild.
 * Ohne Karte oder wenn das Kartenbild nicht gelingt, steht die Linie auf neutralem Grund.
 */
class TrackImageMaker(
    private val context: Context,
    private val lib: LibraryDao,
    private val mapImage: suspend (GeoBox) -> MapImage?,
) {
    /** null, wenn es den Track nicht mehr gibt. [elevation] liefert das (zwischengespeicherte) Höhenprofil. */
    suspend fun make(trackId: Long, elevation: suspend (TrackEntity) -> ElevationProfile?): TrackImageFile? {
        val track = lib.track(trackId) ?: return null
        val points = lib.trackPoints(trackId)
        val profile = elevation(track)
        val (summary, line) = withContext(Dispatchers.Default) { Library.summary(track, points) to TrackImage.thin(points) }
        val region = TrackImage.region(line.map { GeoPoint(it.lat, it.lon) })
        val snapshot = region?.let { snapshot(it) }
        val png = withContext(Dispatchers.Default) {
            val values = TrackImage.values(summary.lengthM, summary.durationMillis, profile, track.plannedAscentM, track.kind == TrackKind.ROUTE)
            val bitmap = draw(track, line, region, snapshot, values, profile)
            snapshot?.bitmap?.recycle()
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            PngChunks.withoutMetadata(out.toByteArray())
        }
        val file = withContext(Dispatchers.IO) {
            File(GeoExporter.newShareDir(context.cacheDir), "${GeoLibrary.safeBase(track.name, "track")}.png").apply { writeBytes(png) }
        }
        return TrackImageFile(file, profile != null)
    }

    /**
     * Kartenbild des Ausschnitts; null ohne Karte, bei Fehler oder Zeitüberschreitung — dann steht die Linie
     * auf neutralem Grund. Auch Ausnahmen (Stil nicht lesbar, Karte kaputt) führen dorthin (Review PR #32).
     */
    private suspend fun snapshot(region: GeoBox): MapImage? = try {
        mapImage(region)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Log.w(TAG, "Kartenbild fehlgeschlagen", e)
        null
    } catch (e: RuntimeException) {
        Log.w(TAG, "Kartenbild fehlgeschlagen", e)
        null
    }

    private fun res(id: Int) = ContextCompat.getColor(context, id)

    private fun draw(
        track: TrackEntity,
        line: List<TrackPointEntity>,
        region: GeoBox?,
        snapshot: MapImage?,
        values: TrackImage.Values,
        profile: ElevationProfile?,
    ): Bitmap {
        val w = TrackImage.WIDTH.toFloat()
        val bitmap = Bitmap.createBitmap(TrackImage.WIDTH, TrackImage.height(profile != null), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(res(R.color.ts_surfaceContainerLow))
        val text = Paint(Paint.ANTI_ALIAS_FLAG)

        // Kopf: Name, darunter Art und Datum.
        text.apply { color = res(R.color.ts_onSurface); textSize = 58f; typeface = Typeface.DEFAULT_BOLD }
        canvas.drawText(fit(track.name, text, w - 2 * PAD), PAD, 82f, text)
        val kind = context.getString(if (track.kind == TrackKind.ROUTE) R.string.library_route else activityLabel(track.activity))
        text.apply { color = res(R.color.ts_onSurfaceVariant); textSize = 38f; typeface = Typeface.DEFAULT }
        canvas.drawText("$kind · ${LiveFormat.dateTime(track.startedAtMillis)}", PAD, 140f, text)

        // Karte mit Linie.
        val box = TrackImage.map
        val pixels: List<ImagePoint> = when {
            snapshot != null -> {
                canvas.drawBitmap(snapshot.bitmap, box.left, box.top, null)
                line.map { p -> snapshot.pixelOf(p.lat, p.lon).let { ImagePoint(box.left + it.x, box.top + it.y) } }
                    .also { logReferences(snapshot.kind, line, it) }
            }
            region != null -> {
                canvas.drawRect(box.left, box.top, box.right, box.bottom, Paint().apply { color = MAP_FALLBACK })
                TrackImage.project(line.map { GeoPoint(it.lat, it.lon) }, region, box)
            }
            else -> emptyList()
        }
        canvas.save()
        canvas.clipRect(box.left, box.top, box.right, box.bottom)
        drawLine(canvas, line, pixels)
        canvas.restore()

        // Werte in vier Spalten.
        val labels = listOf(R.string.share_image_distance, R.string.share_image_duration, R.string.share_image_ascent, R.string.share_image_descent)
        val shown = listOf(values.distance, values.duration, values.ascent, values.descent)
        val column = w / 4
        labels.zip(shown).forEachIndexed { i, (label, value) ->
            val x = column * i + column / 2
            text.apply { textAlign = Paint.Align.CENTER; color = res(R.color.ts_onSurfaceVariant); textSize = 34f; typeface = Typeface.DEFAULT }
            canvas.drawText(context.getString(label), x, TrackImage.values.top + 72f, text)
            text.apply { color = res(R.color.ts_onSurface); textSize = 54f; typeface = Typeface.DEFAULT_BOLD }
            canvas.drawText(fit(value, text, column - 16f), x, TrackImage.values.top + 148f, text)
        }
        text.textAlign = Paint.Align.LEFT

        profile?.let { drawProfile(canvas, it, text) }

        // Fuß: Kartenquelle und App.
        text.apply { color = res(R.color.ts_onSurfaceVariant); textSize = 27f; typeface = Typeface.DEFAULT; textAlign = Paint.Align.CENTER }
        val footer = if (snapshot?.kind == MapKind.MAPSFORGE) R.string.share_image_footer_oam else R.string.share_image_footer
        canvas.drawText(fit(context.getString(footer), text, w - 2 * PAD), w / 2, bitmap.height - 38f, text)
        return bitmap
    }

    /**
     * Messzeilen für den Deckungs-Vergleich der Kartenmotoren (tools/container/image_check.py): Start, Mitte und Ziel
     * mit Stelle und Bildpunkt. Nur nach `adb shell setprop log.tag.TsImage DEBUG`, sonst still.
     */
    private fun logReferences(kind: MapKind, line: List<TrackPointEntity>, pixels: List<ImagePoint>) {
        if (!Log.isLoggable(MEASURE_TAG, Log.DEBUG)) return
        listOf("start" to 0, "mitte" to line.size / 2, "ziel" to line.lastIndex).forEach { (name, i) ->
            Log.d(MEASURE_TAG, "Referenz $kind $name ${line[i].lat},${line[i].lon} -> ${pixels[i].x},${pixels[i].y}")
        }
    }

    /** Linie je Abschnitt (Pausen trennen), weiß umrandet; Start grün, Ziel in Linienfarbe. */
    private fun drawLine(canvas: Canvas, line: List<TrackPointEntity>, pixels: List<ImagePoint>) {
        if (pixels.isEmpty()) return
        val path = Path()
        pixels.forEachIndexed { i, p ->
            if (i == 0 || line[i].segment != line[i - 1].segment) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(path, stroke.apply { color = WHITE; strokeWidth = 16f })
        canvas.drawPath(path, stroke.apply { color = LINE; strokeWidth = 9f })
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        listOf(pixels.first() to START, pixels.last() to LINE).forEach { (p, c) ->
            canvas.drawCircle(p.x, p.y, 17f, dot.apply { color = WHITE })
            canvas.drawCircle(p.x, p.y, 12f, dot.apply { color = c })
        }
    }

    private fun drawProfile(canvas: Canvas, profile: ElevationProfile, text: Paint) {
        val area = TrackImage.profile
        text.apply { color = res(R.color.ts_onSurfaceVariant); textSize = 34f; typeface = Typeface.DEFAULT; textAlign = Paint.Align.LEFT }
        canvas.drawText(context.getString(R.string.share_image_profile), PAD, area.top + 44f, text)
        val chart = ImageBox(area.left + 150f, area.top + 70f, area.right - PAD, area.bottom - 62f)
        val curve = TrackImage.profileLine(profile, chart)
        if (curve.size < 2) return
        val line = Path().apply { curve.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
        val fill = Path(line).apply { lineTo(curve.last().x, chart.bottom); lineTo(curve.first().x, chart.bottom); close() }
        canvas.drawPath(fill, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = res(R.color.ts_primaryContainer) })
        canvas.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 5f; strokeJoin = Paint.Join.ROUND; color = res(R.color.ts_primary)
        })
        // Achsen: höchste/tiefste Höhe links, Weg unten.
        text.apply { textSize = 30f; textAlign = Paint.Align.RIGHT }
        val (low, high) = Elevation.axis(profile)
        canvas.drawText("${high.toInt()} m", chart.left - 16f, chart.top + 24f, text)
        canvas.drawText("${low.toInt()} m", chart.left - 16f, chart.bottom, text)
        text.textAlign = Paint.Align.LEFT
        canvas.drawText("0", chart.left, chart.bottom + 42f, text)
        text.textAlign = Paint.Align.RIGHT
        canvas.drawText(Measure.plain(LiveFormat.distance(profile.lengthM)), chart.right, chart.bottom + 42f, text)
        text.textAlign = Paint.Align.LEFT
    }

    /** Text auf [maxWidth] kürzen, mit „…“. */
    private fun fit(s: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(s) <= maxWidth) return s
        val n = paint.breakText(s, true, maxWidth - paint.measureText("…"), null)
        return s.take(n).trimEnd() + "…"
    }

    private fun activityLabel(activity: TrackActivity) = when (activity) {
        TrackActivity.WALK -> R.string.activity_walk
        TrackActivity.BIKE -> R.string.activity_bike
    }

    private companion object {
        const val TAG = "TrailScoutImage"
        const val MEASURE_TAG = "TsImage"
        const val PAD = 48f

        // Kartenfarben (wie die Karten-Layer, nicht aus der App-Palette): Linie wie die Aufzeichnung (TrackLine),
        // Start grün, heller Grund ohne Kartenbild.
        const val LINE = 0xFFE0451F.toInt()
        const val START = 0xFF2E9D4F.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val MAP_FALLBACK = 0xFFEDEBE4.toInt()
    }
}

package de.ctreitges.locuscraft.map.mapsforge

import android.content.Context
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackFingerprint
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.map.LineShape
import de.ctreitges.locuscraft.map.MapHitTest
import de.ctreitges.locuscraft.map.MapLayers
import de.ctreitges.locuscraft.map.OverlayStyle
import de.ctreitges.locuscraft.map.TrackLineFiles
import de.ctreitges.locuscraft.map.TrackShapeCache
import de.ctreitges.locuscraft.map.WebMercator
import de.ctreitges.locuscraft.planner.OffRoad
import de.ctreitges.locuscraft.planner.PlanGeoJson
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.points.PointSymbolBitmap
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.mapsforge.map.layer.Layer
import java.io.File

/**
 * [MapLayers] auf der OpenAndroMaps-Karte (Goal 2026-12-08-trailscout-mapsforge, Teil 3): selbst gezeichnete Ebenen
 * in derselben Reihenfolge und demselben Aussehen ([OverlayStyle]) wie bei MapLibre. Linien liegen als [LineShape] im
 * Speicher (je sichtbarem gespeichertem Track einmal gelesen, ausgedünnt je Zoomstufe). Den Treffer-Test für Tippen
 * rechnet [MapHitTest] in Weltbildpunkten, damit er bei gedrehter Karte gleich trifft.
 */
class MapsforgeLayers(context: Context, iconSizePx: Int, private val plannerHitPx: Float) : MapLayers {
    private val density = context.resources.displayMetrics.density
    private val savedTracks = LineOverlay(linePaint(OverlayStyle.SAVED_TRACK_COLOR, OverlayStyle.SAVED_TRACK_WIDTH_DP, density))
    private val recording = LineOverlay(linePaint(OverlayStyle.RECORDING_COLOR, OverlayStyle.RECORDING_WIDTH_DP, density))
    private val navigation = LineOverlay(linePaint(OverlayStyle.NAVIGATION_COLOR, OverlayStyle.NAVIGATION_WIDTH_DP, density))
    private val points = PointOverlay(
        bitmaps = PointSymbol.entries.associateWith { PointSymbolBitmap.draw(context.applicationContext, it, iconSizePx) },
        iconSizePx = iconSizePx,
        density = density,
    )
    private val planner = PlanOverlay(density)
    private val target = TargetOverlay(density)

    /** Ebenen von unten nach oben, über der Grundkarte und unter dem Standort-Pfeil (MapsforgeEngine). */
    internal val all: List<Layer> = listOf(savedTracks, recording, navigation, points, planner, target)

    /** Linie je sichtbarem gespeichertem Track; nur aus dem Sammler von MapOverlays nacheinander benutzt. */
    private val trackShapes = TrackShapeCache(TrackLineFiles(File(context.cacheDir, "track-shapes"), ".bin"))

    override suspend fun showSavedTracks(
        ids: List<Long>,
        fingerprints: List<TrackFingerprint>,
        readPoints: suspend (missing: List<Long>) -> List<TrackPointEntity>,
    ) {
        withContext(Dispatchers.IO) { trackShapes.loadFiles(ids, fingerprints) }
        val read = readPoints(trackShapes.missing(ids))
        // IO statt Default: update legt neue Linien als Datei ab.
        savedTracks.shapes = withContext(Dispatchers.IO) { trackShapes.update(ids, read) }
    }

    override fun showRecording(points: List<TrackPointEntity>) {
        recording.shapes = if (points.isEmpty()) emptyList() else listOf(TrackShapeCache.shapeOf(points))
    }

    override fun showGuidedLine(line: List<GeoPoint>?) {
        navigation.shapes = line?.let { listOf(LineShape.of(listOf(it))) } ?: emptyList()
    }

    override fun showPoints(points: List<PointEntity>, selected: PointEntity?) {
        this.points.items = points.map { item(it) } + listOfNotNull(selected?.let { item(it, selected = true) })
    }

    private fun item(p: PointEntity, selected: Boolean = false) =
        PointOverlay.Item(p.id, WebMercator.x(p.lon), WebMercator.y(p.lat), p.name, PointSymbol.of(p.symbol), selected)

    override fun showPlan(route: List<GeoPoint>, offRoad: List<OffRoad>, plan: RoutePlan?) {
        val planPoints = plan?.let { pl ->
            pl.points.mapIndexed { i, p ->
                PlanOverlay.PlanPoint(i, WebMercator.x(p.lon), WebMercator.y(p.lat), PlanGeoJson.label(pl, i), PlanGeoJson.color(pl, i), i == pl.selected)
            }
        }
        planner.state = PlanOverlay.State(
            route = LineShape.of(listOf(route)),
            offRoad = LineShape.of(offRoad.map { listOf(it.from, it.to) }),
            points = planPoints ?: emptyList(),
        )
    }

    override fun showTarget(point: GeoPoint?) {
        target.target = point?.let { WebMercator.x(it.lon) to WebMercator.y(it.lat) }
    }

    /**
     * Id des Punkts unter [tap] (Symbol oder gezeichneter Name, wie MapLibre); [mapSizePx] = Weltgröße in Bildpunkten der
     * aktuellen Zoomstufe, [degrees] = Drehung des Kartenbilds (Mapsforge).
     */
    fun pointIdAt(tap: GeoPoint, mapSizePx: Double, degrees: Double): Long? =
        points.idAt(WebMercator.x(tap.lon) * mapSizePx, WebMercator.y(tap.lat) * mapSizePx, mapSizePx, degrees)

    /**
     * Index des Planerpunkts unter [tap]: großzügig wie bei MapLibre — der Kreis samt Rand plus [plannerHitPx] um die
     * getippte Stelle.
     */
    fun plannerPointIndexAt(tap: GeoPoint, mapSizePx: Double): Int? {
        val pts = planner.state.points
        val i = MapHitTest.nearest(
            tap = tap,
            xs = DoubleArray(pts.size) { pts[it].x },
            ys = DoubleArray(pts.size) { pts[it].y },
            radiiPx = DoubleArray(pts.size) { OverlayStyle.planPointHitRadiusPx(pts[it].selected, plannerHitPx, density) },
            mapSizePx = mapSizePx,
        )
        return i?.let { pts[it].index }
    }
}

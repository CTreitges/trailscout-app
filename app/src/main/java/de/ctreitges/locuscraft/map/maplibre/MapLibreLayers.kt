package de.ctreitges.locuscraft.map.maplibre

import android.content.Context
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackFingerprint
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.map.MapLayers
import de.ctreitges.locuscraft.map.PointGeoJson
import de.ctreitges.locuscraft.map.TrackFeatureCache
import de.ctreitges.locuscraft.map.TrackLineFiles
import de.ctreitges.locuscraft.planner.OffRoad
import de.ctreitges.locuscraft.planner.PlanGeoJson
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.recording.TrackGeoJson
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.maps.Style
import java.io.File

/**
 * [MapLayers] mit MapLibre: je Ebene eine GeoJSON-Quelle mit Stil-Ebenen. Der Standort-Pfeil liegt über allem: beim
 * ersten Stil kommt er danach (MapLibreLocation); nach einem Kartenwechsel steht er schon im neuen Stil, dann kommen
 * die eigenen Ebenen darunter ([belowLocation]).
 */
class MapLibreLayers(context: Context, iconSizePx: Int, plannerHitPx: Float) : MapLayers {
    private val savedTracks = TrackLine.SAVED
    private val recording = TrackLine()
    private val navigation = TrackLine.NAVIGATION
    val points = PointLayer(context, iconSizePx)
    val planner = PlannerLayer(plannerHitPx)
    private val target = TargetLayer()

    /**
     * Fertige Linien gespeicherter Tracks: im Speicher je sichtbarem Track, als Datei über den Prozess hinaus
     * (schneller App-Start, Todo 01a23666-ce34).
     */
    private val trackCache = TrackFeatureCache(TrackLineFiles(File(context.cacheDir, "track-lines")))

    /** Nach jedem Laden eines Stils, vor der Standort-Komponente. */
    fun attach(style: Style) {
        val below = belowLocation(style.layers.map { it.id })
        savedTracks.attach(style, below)
        recording.attach(style, below)
        navigation.attach(style, below)
        points.attach(style, below)
        planner.attach(style, below)
        target.attach(style, below)
    }

    override suspend fun showSavedTracks(
        ids: List<Long>,
        fingerprints: List<TrackFingerprint>,
        readPoints: suspend (missing: List<Long>) -> List<TrackPointEntity>,
    ) {
        withContext(Dispatchers.IO) { trackCache.loadFiles(ids, fingerprints) }
        val read = readPoints(trackCache.missing(ids))
        // IO statt Default: collection legt neue Linien als Datei ab.
        val geoJson = withContext(Dispatchers.IO) { trackCache.collection(ids, read) }
        savedTracks.show(geoJson)
    }

    override fun showRecording(points: List<TrackPointEntity>) {
        recording.show(if (points.isEmpty()) TrackLine.EMPTY else TrackGeoJson.multiLine(points))
    }

    override fun showGuidedLine(line: List<GeoPoint>?) {
        navigation.show(line?.let { PlanGeoJson.line(it) } ?: TrackLine.EMPTY)
    }

    override fun showPoints(points: List<PointEntity>) {
        this.points.show(PointGeoJson.collection(points))
    }

    override fun showPlan(route: List<GeoPoint>, offRoad: List<OffRoad>, plan: RoutePlan?) {
        planner.show(
            line = PlanGeoJson.line(route),
            offRoad = PlanGeoJson.offRoad(offRoad),
            points = plan?.let { PlanGeoJson.points(it) } ?: PlanGeoJson.EMPTY,
        )
    }

    override fun showTarget(point: GeoPoint?) {
        target.show(point)
    }

    // Context7: MapLibre Native Android — Style.addLayerBelow/addLayer (Style.java). Ebenen-Namen der Standort-Komponente
    // nicht in der Doku: aus LocationComponentConstants im APK (android-sdk 13.8.0) gelesen.
    companion object {
        /**
         * Ebene, unter die die eigenen Ebenen gehören, damit der Standort-Pfeil oben bleibt; null = obenauf.
         * [layerIds] = Ebenen des Stils von unten nach oben.
         */
        fun belowLocation(layerIds: List<String>): String? = layerIds.firstOrNull { it.startsWith(LOCATION_LAYER_PREFIX) }

        /** Ebenen der Standort-Komponente von MapLibre (LocationComponentConstants, z. B. „mapbox-location-shadow-layer“). */
        private const val LOCATION_LAYER_PREFIX = "mapbox-location-"
    }
}

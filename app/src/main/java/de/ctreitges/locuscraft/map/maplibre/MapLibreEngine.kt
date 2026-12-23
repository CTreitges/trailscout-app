package de.ctreitges.locuscraft.map.maplibre

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.map.LineFit
import de.ctreitges.locuscraft.map.MapArea
import de.ctreitges.locuscraft.map.MapEngine
import de.ctreitges.locuscraft.map.MapImage
import de.ctreitges.locuscraft.map.MapKind
import de.ctreitges.locuscraft.map.MapPosition
import de.ctreitges.locuscraft.map.MapScale
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.map.MapTap
import de.ctreitges.locuscraft.map.MapTapListener
import de.ctreitges.locuscraft.map.MapZoom
import de.ctreitges.locuscraft.map.OfflineStyle
import de.ctreitges.locuscraft.map.ScaleReporter
import de.ctreitges.locuscraft.map.VisibleBox
import de.ctreitges.locuscraft.map.ZoomSteps
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.track.GeoPoint
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdate
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.gestures.MoveGestureDetector
import org.maplibre.android.gestures.RotateGestureDetector
import org.maplibre.android.gestures.StandardScaleGestureDetector
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.maps.UiSettings
import java.io.File
import kotlin.math.pow

/**
 * Bedienelemente und Vorlesetexte kommen von der App, nicht von MapLibre: oben links die eigene Kompassnadel
 * (`CompassNeedle`), unten links die eigene Quellenangabe (`MapSources`), die auch nennt, was im „i“ stand.
 */
internal fun useOwnControls(view: View, settings: UiSettings) {
    settings.isCompassEnabled = false
    settings.isAttributionEnabled = false
    view.contentDescription = view.context.getString(R.string.shell_group_map) // sonst englisch
}

/**
 * [MapEngine] mit MapLibre Native für PMTiles-Karten (ADR 0001): Offline-Stil mit der Kartendatei, eigene Ebenen als
 * GeoJSON-Quellen, Standort über MapLibres Standort-Komponente. [activity] ist die Activity (Ansicht, Erlaubnisse).
 */
// Context7: MapLibre Native Android — MapLibre.getInstance vor der MapView, Lebenszyklus an die MapView weiterreichen;
// MapView.getMapAsync, setStyle(Style.Builder().fromJson), easeCamera mit Dauer; addOnMapLongClickListener /
// addOnMapClickListener (true = Ereignis verbraucht); camera/gesture-detector.md: addOnMoveListener, addOnScaleListener,
// addOnRotateListener (…Begin = Nutzer bewegt die Karte); camera/max-min-zoom.md: MapLibreMap.setMaxZoomPreference.
class MapLibreEngine(
    private val activity: Context,
    savedInstanceState: Bundle?,
    iconSizePx: Int,
    plannerHitPx: Float,
) : MapEngine {
    private val mapView: MapView
    private var map: MapLibreMap? = null
    private val zoomSteps = ZoomSteps(ZOOM_MS.toLong(), SystemClock::uptimeMillis)

    init {
        MapLibre.getInstance(activity)
        mapView = MapView(activity).apply { onCreate(savedInstanceState) }
        mapView.getMapAsync { ready ->
            map = ready
            useOwnControls(mapView, ready.uiSettings)
            // Ohne Vorgabe zoomt MapLibre bis 25,5, weit über die Daten der Karte (Todo 01a25a74-0228).
            ready.setMaxZoomPreference(MapZoom.MAX)
        }
    }

    override val view: View get() = mapView
    override val layers = MapLibreLayers(activity.applicationContext, iconSizePx, plannerHitPx)
    override val location = MapLibreLocation(activity, mapView)

    override val kind = MapKind.PMTILES

    override fun showMap(source: MapSource, onMapLoaded: () -> Unit, onReady: () -> Unit) {
        val file = pmtilesFile(source)
        val styleJson = activity.assets.open(OfflineStyle.ASSET_PATH).bufferedReader().use { it.readText() }
        mapView.getMapAsync { map ->
            map.setStyle(Style.Builder().fromJson(OfflineStyle.forMap(styleJson, file.absolutePath))) { style ->
                onMapLoaded()
                layers.attach(style) // vor dem Standort, damit der Pfeil über Linien und Punkten liegt
                location.attach(map, style)
                onReady()
            }
        }
    }

    override fun position(): MapPosition? {
        val camera = map?.cameraPosition ?: return null
        return MapPosition(camera.target?.let { GeoPoint(it.latitude, it.longitude) }, camera.zoom, camera.bearing)
    }

    // MapLibre Native android-v13.8.0, Projection.getVisibleRegion(): die Stellen in den vier Ecken der Ansicht, ohne
    // Innenabstand. Für eine Ecke im Himmel nennt screenCoordinateToTileCoordinate (transform_state.cpp) die Stelle unter der Kamera.
    override fun visibleBox(): GeoBox? {
        val map = map ?: return null
        val (center, zoom, bearing) = position() ?: return null
        val worldPx = WORLD_DP * activity.resources.displayMetrics.density * 2.0.pow(zoom)
        val flat = center?.let { VisibleBox.of(it, mapView.width, mapView.height, bearing, worldPx) } ?: return null
        val seen = map.projection.visibleRegion
        fun spots(vararg corners: LatLng?) = corners.filterNotNull().map { GeoPoint(it.latitude, it.longitude) }
        return VisibleBox.tilted(flat, center, bearing, top = spots(seen.farLeft, seen.farRight), bottom = spots(seen.nearLeft, seen.nearRight))
    }

    override fun setPosition(position: MapPosition) {
        val center = position.center ?: return
        val map = map ?: return
        location.keepFollowing {
            map.cameraPosition = CameraPosition.Builder().target(LatLng(center.lat, center.lon))
                .zoom(position.zoom).bearing(position.bearing).tilt(map.cameraPosition.tilt).build()
        }
    }

    override fun moveTo(center: GeoPoint, zoom: Double) {
        map?.cameraPosition = CameraPosition.Builder()
            .target(LatLng(center.lat, center.lon)).zoom(zoom).bearing(0.0).tilt(0.0).build()
    }

    override fun easeTo(point: GeoPoint, zoom: Double, durationMs: Int) {
        ease(CameraUpdateFactory.newLatLngZoom(LatLng(point.lat, point.lon), zoom), durationMs)
    }

    override fun easeToAll(points: List<GeoPoint>, area: () -> MapArea, closest: Double, durationMs: Int) {
        mapView.getMapAsync { map ->
            mapView.post {
                val bearing = map.cameraPosition.bearing
                val worldPx = WORLD_DP * activity.resources.displayMetrics.density
                val view = LineFit.view(
                    points, area(), mapView.width, mapView.height, bearing, worldPx, map.minZoomLevel..minOf(closest, map.maxZoomLevel),
                )
                val camera = CameraPosition.Builder()
                    .target(LatLng(view.center.lat, view.center.lon)).zoom(view.zoom).bearing(bearing).tilt(0.0).build()
                map.easeCamera(CameraUpdateFactory.newCameraPosition(camera), durationMs)
            }
        }
    }

    private fun ease(update: CameraUpdate, durationMs: Int) {
        mapView.getMapAsync { map -> mapView.post { map.easeCamera(update, durationMs) } }
    }

    override fun zoomBy(steps: Int) {
        val map = map ?: return
        val zoom = zoomSteps.next(map.cameraPosition.zoom, steps, map.minZoomLevel)
        if (!location.zoomWhileFollowing(zoom, ZOOM_MS.toLong())) map.easeCamera(CameraUpdateFactory.zoomTo(zoom), ZOOM_MS)
    }

    override fun onMetersPerPixelChanged(listener: (Double) -> Unit) {
        val reporter = ScaleReporter(listener)
        val worldPx = WORLD_DP * activity.resources.displayMetrics.density
        mapView.getMapAsync { map ->
            fun report() {
                val camera = map.cameraPosition
                camera.target?.let { reporter.report(MapScale.metersPerPixel(it.latitude, worldPx * 2.0.pow(camera.zoom))) }
            }
            report()
            map.addOnCameraMoveListener { report() }
        }
    }

    override fun onBearingChanged(listener: (Float) -> Unit) {
        mapView.getMapAsync { map ->
            listener(map.cameraPosition.bearing.toFloat())
            map.addOnCameraMoveListener { listener(map.cameraPosition.bearing.toFloat()) }
        }
    }

    override fun onUserGesture(listener: () -> Unit) {
        mapView.getMapAsync { map ->
            map.addOnMoveListener(object : MapLibreMap.OnMoveListener {
                override fun onMoveBegin(detector: MoveGestureDetector) = listener()
                override fun onMove(detector: MoveGestureDetector) = Unit
                override fun onMoveEnd(detector: MoveGestureDetector) = Unit
            })
            map.addOnScaleListener(object : MapLibreMap.OnScaleListener {
                override fun onScaleBegin(detector: StandardScaleGestureDetector) = listener()
                override fun onScale(detector: StandardScaleGestureDetector) = Unit
                override fun onScaleEnd(detector: StandardScaleGestureDetector) = Unit
            })
            map.addOnRotateListener(object : MapLibreMap.OnRotateListener {
                override fun onRotateBegin(detector: RotateGestureDetector) = listener()
                override fun onRotate(detector: RotateGestureDetector) = Unit
                override fun onRotateEnd(detector: RotateGestureDetector) = Unit
            })
        }
    }

    override fun setTapListener(listener: MapTapListener) {
        mapView.getMapAsync { map ->
            map.addOnMapLongClickListener { latLng ->
                listener.onLongPress(GeoPoint(latLng.latitude, latLng.longitude))
                true
            }
            map.addOnMapClickListener { latLng -> listener.onTap(Tap(map, latLng)) }
        }
    }

    /** Treffer über die gezeichneten Ebenen (queryRenderedFeatures). */
    private inner class Tap(private val map: MapLibreMap, private val latLng: LatLng) : MapTap {
        override val point: GeoPoint get() = GeoPoint(latLng.latitude, latLng.longitude)
        override fun plannerPointIndex(): Int? = layers.planner.pointIndexAt(map, latLng)
        override fun pointId(): Long? = layers.points.pointIdAt(map, latLng)
    }

    override suspend fun image(source: MapSource, region: GeoBox): MapImage? = MapLibreSnapshot.image(activity, pmtilesFile(source), region)

    /** MainActivity gibt diesem Motor nur PMTiles-Karten (andere Art = anderer Motor). */
    private fun pmtilesFile(source: MapSource): File =
        requireNotNull((source as? MapSource.Pmtiles)?.file) { "MapLibre zeigt nur PMTiles, nicht ${source.kind}" }

    override fun onStart() = mapView.onStart()
    override fun onResume() = mapView.onResume()
    override fun onPause() = mapView.onPause()
    override fun onStop() = mapView.onStop()
    override fun onLowMemory() = mapView.onLowMemory()
    override fun onDestroy() {
        location.release()
        mapView.onDestroy()
    }
    override fun onSaveInstanceState(outState: Bundle) = mapView.onSaveInstanceState(outState)

    private companion object {
        const val ZOOM_MS = 300

        /** Welt bei Zoom 0 in dp (MapLibre, Web-Mercator). */
        const val WORLD_DP = 512.0
    }
}

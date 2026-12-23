package de.ctreitges.locuscraft.map.maplibre

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import de.ctreitges.locuscraft.location.DetachableLocationListener
import de.ctreitges.locuscraft.location.FollowStart
import de.ctreitges.locuscraft.location.HeadingEngine
import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.location.MapLocation
import de.ctreitges.locuscraft.location.MapLocation.Companion.toCourseFix
import de.ctreitges.locuscraft.map.FollowCamera
import de.ctreitges.locuscraft.map.MapRotation
import de.ctreitges.locuscraft.map.RotationMode
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.track.GeoPoint
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.gestures.RotateGestureDetector
import org.maplibre.android.location.LocationComponent
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.engine.LocationEngineRequest
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/**
 * [MapLocation] über die Standort-Komponente von MapLibre: Pfeil mit Blickrichtung (Kompass),
 * Genauigkeitskreis, grau nach [LocationState.STALE_AFTER_MS] ohne neue Position.
 * Die Position kommt vom Standard-Standortdienst (LocationManager, Anbieter gps/network) — kein Google-Dienst nötig.
 *
 * Kartendrehung (F12, Regeln in [MapRotation]): Beim Folgen dreht MapLibre die Karte im Kamera-Modus „Kompass“ selbst;
 * woher die Richtung kommt (Sensor oder GPS-Kurs), entscheidet die [HeadingEngine].
 */
// Context7: MapLibre Native Android — location-component.md (activateLocationComponent, CameraMode.TRACKING,
// LocationEngineRequest); Signaturen gegen android-sdk 13.8.0 (javap) geprüft. Ebenso per javap geprüft: eine
// Zwei-Finger-Drehung beendet im Modus TRACKING_COMPASS das Folgen (CameraMode.NONE), setCameraMode mit gleichem Modus
// startet keinen Übergang, und jede Kamerafahrt der App setzt CameraMode.NONE.
class MapLibreLocation(private val context: Context, private val mapView: MapView) : MapLocation {
    private var onRotationChanged: (RotationMode) -> Unit = {}
    private var onFollowingChanged: (Boolean) -> Unit = {}
    private var component: LocationComponent? = null
    private var heading: HeadingEngine? = null
    private val handler = Handler(Looper.getMainLooper())

    override var rotation: RotationMode = RotationMode.NORTH_UP
        private set

    override fun connect(rotation: RotationMode, onRotationChanged: (RotationMode) -> Unit, onFollowingChanged: (Boolean) -> Unit) {
        this.rotation = rotation
        this.onRotationChanged = onRotationChanged
        this.onFollowingChanged = onFollowingChanged
    }

    private var lastCameraMode = CameraMode.NONE

    /** Gerade eben (in derselben Gesten-Auswertung) hat MapLibre das Drehen mit Richtung beendet. */
    private var headingTrackingJustEnded = false

    private var started = false
    private var feeding = false
    private val gpsListener = DetachableLocationListener { heading?.onLocation(it.toCourseFix()) }

    /** Einmal je Karte nach dem Laden des Stils; ein späterer Stilwechsel behält die Komponente. */
    fun attach(map: MapLibreMap, style: Style) {
        val c = map.locationComponent
        if (!c.isLocationComponentActivated) {
            val options = options(LocationState.STALE_AFTER_MS)
            val request = LocationEngineRequest.Builder(UPDATE_INTERVAL_MS)
                .setFastestInterval(UPDATE_INTERVAL_MS)
                .setPriority(LocationEngineRequest.PRIORITY_HIGH_ACCURACY)
                .build()
            c.activateLocationComponent(
                LocationComponentActivationOptions.builder(context, style)
                    .locationComponentOptions(options)
                    .useDefaultLocationEngine(true)
                    .locationEngineRequest(request)
                    .build(),
            )
            // Quelle stellt updateCourseFeed() am Ende von attach ein.
            heading = HeadingEngine(c.compassEngine?.let { MapLibreCompassSensor(it) }).also { c.compassEngine = HeadingCompass(it) }
            c.addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
                override fun onCameraTrackingDismissed() = onFollowingChanged(false)
                override fun onCameraTrackingChanged(currentMode: Int) {
                    if (lastCameraMode == CameraMode.TRACKING_COMPASS && currentMode == CameraMode.NONE) {
                        headingTrackingJustEnded = true
                        handler.post { headingTrackingJustEnded = false }
                    }
                    lastCameraMode = currentMode
                    onFollowingChanged(isTracking(currentMode))
                }
            })
            map.addOnRotateListener(object : MapLibreMap.OnRotateListener {
                override fun onRotateBegin(detector: RotateGestureDetector) = onRotateGesture()
                override fun onRotate(detector: RotateGestureDetector) = Unit
                override fun onRotateEnd(detector: RotateGestureDetector) = Unit
            })
        }
        component = c
        updateCourseFeed()
    }

    override val isAttached: Boolean get() = component != null

    @SuppressLint("MissingPermission")
    override fun setEnabled(enabled: Boolean, staleAfterMs: Long) {
        val c = component ?: return
        if (enabled && c.locationComponentOptions.staleStateTimeout() != staleAfterMs) c.applyStyle(options(staleAfterMs))
        if (c.isLocationComponentEnabled != enabled) {
            c.isLocationComponentEnabled = enabled
            if (enabled) c.renderMode = RenderMode.COMPASS
        }
        updateCourseFeed()
    }

    override fun setStarted(started: Boolean) {
        this.started = started
        updateCourseFeed()
    }

    /**
     * Beim Abbau der Kartenansicht: Kurs-Positionen abmelden; der Zuhörer vergisst dieses Objekt, weil LocationManager
     * ihn noch eine Weile festhält ([DetachableLocationListener], Teil 5: sonst eine beendete Activity je Kartenwechsel).
     */
    fun release() {
        setStarted(false)
        gpsListener.detach()
    }

    override fun follow() {
        mapView.getMapAsync { map -> follow(map) }
    }

    /** Norden oben → 0°, Fahrtrichtung/Kompass → MapLibre dreht mit, frei gedreht → bleibt. */
    private fun follow(map: MapLibreMap) {
        val c = component ?: return
        if (!c.isLocationComponentEnabled) return
        val zoom = LocationState.followZoom(map.cameraPosition.zoom)
        val bearing = MapRotation.bearingOnSwitch(rotation)
        val target = trackingMode()
        when (LocationState.followStart(alreadyTracking = isTracking(c.cameraMode), hasFix = c.lastKnownLocation != null)) {
            // Noch keine Position (Kaltstart, frischer Prozess): MapLibre verwirft Zoom-Übergänge ohne Position, die
            // Karte blieb in der Weltansicht (N6). Darum Zoom sofort an der Kamera setzen; die erste Position holt sie.
            FollowStart.ZOOM_NOW -> {
                val camera = CameraPosition.Builder(map.cameraPosition).tilt(0.0)
                bearing?.let { camera.bearing(it) }
                zoom?.let { camera.zoom(it) }
                map.moveCamera(CameraUpdateFactory.newCameraPosition(camera.build()))
                c.cameraMode = target
            }
            FollowStart.ZOOM_WHILE_TRACKING -> {
                if (c.cameraMode != target) c.cameraMode = target
                zoom?.let { c.zoomWhileTracking(it, FOLLOW_ANIMATION_MS) }
            }
            FollowStart.TRANSITION -> c.setCameraMode(target, FOLLOW_ANIMATION_MS, zoom, bearing, 0.0, null)
        }
    }

    /**
     * Zoom-Knöpfe beim Folgen: MapLibre zoomt dann nur über die Standort-Komponente, ohne das Folgen zu lösen. false =
     * die Karte folgt nicht oder hat noch keine Position (dann verwirft MapLibre den Zoom); die Kamera zoomt selbst.
     */
    // Context7: MapLibre Native Android — LocationComponent.zoomWhileTracking(zoom, Dauer) nur mit CameraMode ≠ NONE.
    internal fun zoomWhileFollowing(zoom: Double, durationMs: Long): Boolean {
        val c = component?.takeIf { it.isLocationComponentEnabled && isTracking(it.cameraMode) && it.lastKnownLocation != null } ?: return false
        c.zoomWhileTracking(zoom, durationMs)
        return true
    }

    /**
     * Die Kamera setzen, ohne das Folgen zu lösen: [move] beendet es (Regel oben), danach folgt die Karte wie vorher. Anders
     * als [zoomWhileFollowing] steht die Kamera damit sofort, auch ohne Position. Folgte sie nicht, bleibt es dabei.
     */
    internal fun keepFollowing(move: () -> Unit) {
        val c = component ?: return move()
        keepMode({ c.cameraMode }, { c.cameraMode = it }, move)
    }

    override fun setRotation(mode: RotationMode) {
        mapView.getMapAsync { map -> setRotation(map, mode) }
    }

    /** Folgt die Karte, stellt MapLibre die Kamera um. Ist der Standort aus, fragt die Activity nach der Erlaubnis. */
    private fun setRotation(map: MapLibreMap, mode: RotationMode) {
        applyMode(mode)
        val c = component?.takeIf { it.isLocationComponentEnabled }
        val bearing = MapRotation.bearingOnSwitch(mode)
        when {
            c == null || !isTracking(c.cameraMode) -> when {
                c != null && MapRotation.isAuto(mode) -> follow(map)
                bearing != null -> map.animateCamera(CameraUpdateFactory.bearingTo(bearing), FOLLOW_ANIMATION_MS.toInt())
            }
            MapRotation.camera(mode, following = true) == FollowCamera.POSITION_AND_HEADING -> c.cameraMode = CameraMode.TRACKING_COMPASS
            bearing == null -> c.cameraMode = CameraMode.TRACKING
            else -> {
                // MapLibre fährt den Übergang (samt Drehung) nur, wenn die Kamera vorher NICHT folgte — auch aus dem
                // Folgen mit Richtung nicht (Container-Test 02.12.: Karte blieb gedreht). Darum kurz lösen, dann mit 0°
                // zurück ins Folgen; ohne Position gibt es keinen Übergang, dann sofort drehen.
                c.cameraMode = CameraMode.NONE
                if (c.lastKnownLocation != null) {
                    c.setCameraMode(CameraMode.TRACKING, FOLLOW_ANIMATION_MS, null, bearing, null, null)
                } else {
                    map.moveCamera(CameraUpdateFactory.bearingTo(bearing))
                    c.cameraMode = CameraMode.TRACKING
                }
            }
        }
    }

    /**
     * Zwei-Finger-Drehung: ab jetzt „frei gedreht“. Drehte MapLibre gerade mit der Richtung, hat es das Folgen eben ganz
     * beendet — die Position folgt aber weiter, nur die Drehung gehört jetzt dem Nutzer.
     */
    private fun onRotateGesture() {
        val c = component ?: return
        val keepFollowing = c.cameraMode == CameraMode.TRACKING_COMPASS ||
            (c.cameraMode == CameraMode.NONE && headingTrackingJustEnded)
        applyMode(MapRotation.onRotateGesture())
        if (keepFollowing) c.cameraMode = CameraMode.TRACKING
    }

    private fun applyMode(mode: RotationMode) {
        if (rotation == mode) return
        rotation = mode
        updateCourseFeed()
        onRotationChanged(mode)
    }

    override fun onCameraNorthUp() {
        if (rotation == RotationMode.FREE) applyMode(RotationMode.NORTH_UP)
    }

    private fun trackingMode(): Int =
        if (MapRotation.camera(rotation, following = true) == FollowCamera.POSITION_AND_HEADING) CameraMode.TRACKING_COMPASS else CameraMode.TRACKING

    /**
     * GPS-Positionen für den Kurs nur im Modus „Fahrtrichtung“, mit genauer Erlaubnis und sichtbarer App; danach die
     * Richtungsquelle passend setzen (ohne Positionen der Kompass, [MapRotation.headingSource]).
     */
    @SuppressLint("MissingPermission")
    private fun updateCourseFeed() {
        val manager = context.getSystemService(LocationManager::class.java)
        val want = manager != null && started && rotation == RotationMode.COURSE_UP &&
            component?.isLocationComponentEnabled == true &&
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (want != feeding && manager != null) {
            feeding = want
            if (!want) {
                manager.removeUpdates(gpsListener)
            } else {
                try {
                    manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, UPDATE_INTERVAL_MS, 0f, gpsListener, Looper.getMainLooper())
                } catch (e: IllegalArgumentException) { // Gerät ohne GPS-Anbieter
                    feeding = false
                } catch (e: SecurityException) {
                    feeding = false
                }
            }
        }
        heading?.source = MapRotation.headingSource(rotation, courseFeed = feeding)
    }

    override fun stopFollowing() {
        val c = component ?: return
        if (c.isLocationComponentActivated && c.cameraMode != CameraMode.NONE) c.cameraMode = CameraMode.NONE
    }

    /**
     * Gestenverwaltung an: ohne sie beendet MapLibre das Folgen bei jedem Beginn einer Verschiebe-Geste — auch bei der
     * kleinen Bewegung, die jede Zwei-Finger-Drehung oder jedes Zoomen mitbringt (Container-Test 02.12.). Mit ihr
     * endet das Folgen erst, wenn die Karte wirklich verschoben wird (Schwellen von MapLibre).
     */
    private fun options(staleAfterMs: Long): LocationComponentOptions = LocationComponentOptions.builder(context)
        .enableStaleState(true)
        .staleStateTimeout(staleAfterMs)
        .trackingGesturesManagement(true)
        .build()

    override fun lastFixNanos(): Long? = component?.takeIf { it.isLocationComponentEnabled }?.lastKnownLocation?.elapsedRealtimeNanos

    override fun lastPosition(): GeoPoint? =
        component?.takeIf { it.isLocationComponentEnabled }?.lastKnownLocation?.let { GeoPoint(it.latitude, it.longitude) }

    override fun lastLocation(): Location? = component?.takeIf { it.isLocationComponentEnabled }?.lastKnownLocation

    override fun lastFix(): LocationFix? = component?.takeIf { it.isLocationComponentEnabled }?.lastKnownLocation?.let {
        LocationFix(GeoPoint(it.latitude, it.longitude), if (it.hasAccuracy()) it.accuracy else null, it.time)
    }

    companion object {
        private const val UPDATE_INTERVAL_MS = 1_000L
        private const val FOLLOW_ANIMATION_MS = 750L

        /** Folgt die Kamera der Position (mit oder ohne Drehung)? */
        fun isTracking(cameraMode: Int): Boolean = cameraMode == CameraMode.TRACKING || cameraMode == CameraMode.TRACKING_COMPASS ||
            cameraMode == CameraMode.TRACKING_GPS || cameraMode == CameraMode.TRACKING_GPS_NORTH

        /** Folgte die Kamera vor [move], folgt sie danach im selben Modus. */
        internal fun keepMode(mode: () -> Int, setMode: (Int) -> Unit, move: () -> Unit) {
            val before = mode()
            move()
            if (isTracking(before)) setMode(before)
        }
    }
}

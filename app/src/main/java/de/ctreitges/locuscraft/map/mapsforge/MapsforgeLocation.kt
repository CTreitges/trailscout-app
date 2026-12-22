package de.ctreitges.locuscraft.map.mapsforge

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import de.ctreitges.locuscraft.BuildConfig
import de.ctreitges.locuscraft.location.DetachableLocationListener
import de.ctreitges.locuscraft.location.HeadingEngine
import de.ctreitges.locuscraft.location.HeadingListener
import de.ctreitges.locuscraft.location.HeadingSensor
import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.location.MapLocation
import de.ctreitges.locuscraft.location.MapLocation.Companion.toCourseFix
import de.ctreitges.locuscraft.map.MapRotation
import de.ctreitges.locuscraft.map.RotationMode
import de.ctreitges.locuscraft.map.newestLastKnownLocation
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.track.GeoPoint
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.model.MapViewPosition
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * [MapLocation] auf der OpenAndroMaps-Karte (Goal 2026-12-08-trailscout-mapsforge, Teil 4). Mapsforge bringt keinen
 * Standort mit, darum hier selbst gebaut — mit denselben Regeln wie bei MapLibre ([MapRotation], [LocationState]):
 * - Position vom Standard-Standortdienst (Anbieter gps, sonst network), nur bei sichtbarer App.
 * - Pfeil und Genauigkeitskreis zeichnet [LocationOverlay]; die Richtung liefert die [HeadingEngine] (Kompass-Sensor
 *   oder GPS-Kurs, je nach Drehmodus).
 * - Folgen: die Mitte gleitet zu jeder neuen Position ([LocationCamera]); in „Fahrtrichtung“/„Kompass“ dreht die Karte
 *   mit der Richtung. Verschieben beendet das Folgen, die Zwei-Finger-Drehung macht „frei gedreht“ und folgt weiter,
 *   Zoomen ändert nichts (die Gesten meldet [GestureMapView]).
 *
 * [zoomOffset] = Mapsforge-Zoom minus App-Zoom (MapsforgeEngine); [onFix] bekommt jede übernommene Position (Missweisung
 * für den Kompass-Sensor); [stopFling] hält den Schwung eines Wischers an (GestureMapView).
 */
// Context7: Mapsforge (/mapsforge/mapsforge) — Signaturen aus mapsforge-map 0.25.0-sources.jar:
// MapViewPosition.setZoomLevel(byte, animated), getZoomLevel/-Min/-Max, getCenter. Android LocationManager:
// requestLocationUpdates(provider, minTimeMs, minDistanceM, listener, looper), getLastKnownLocation.
class MapsforgeLocation internal constructor(
    private val context: Context,
    private val position: MapViewPosition,
    private val overlay: LocationOverlay,
    private val tileSize: Int,
    pivot: () -> Pair<Float, Float>,
    private val zoomOffset: () -> Double,
    sensor: HeadingSensor?,
    private val onFix: (Location) -> Unit = {},
    private val stopFling: () -> Unit = {},
) : MapLocation {
    private var onRotationChanged: (RotationMode) -> Unit = {}
    private var onFollowingChanged: (Boolean) -> Unit = {}
    private val handler = Handler(Looper.getMainLooper())
    private val camera = LocationCamera(position, tileSize, pivot, SystemClock::uptimeMillis, ::requestFrame, ::logCamera)
    private val frame = Runnable { camera.onFrame() }
    private val staleCheck = Runnable { showMarker() }
    private val heading = HeadingEngine(sensor)

    override var rotation: RotationMode = RotationMode.NORTH_UP
        private set

    private var attached = false
    private var enabled = false
    private var started = false
    private var following = false

    /** Standortdienst und Richtung sind angemeldet (eingeschaltet und App sichtbar). */
    private var feeding = false

    /** GPS-Positionen kommen an und die Erlaubnis ist genau: nur dann taugt der Kurs für „Fahrtrichtung“. */
    private var gpsFeed = false

    /** Mit welcher Erlaubnis angemeldet wurde: wird aus „ungefähr“ später „genau“, meldet [updateFeed] neu an. */
    private var fineAtRequest = false
    private var staleAfterMs = LocationState.STALE_AFTER_MS
    private var last: Location? = null
    private var lastGpsNanos: Long? = null

    /** Richtung, mit der der Pfeil gezeichnet ist; null = noch keine bekannt (Punkt ohne Pfeilspitze). */
    private var arrowHeading: Float? = null

    // Je Anbieter ein eigener Zuhörer: so meldet jeder für sich an und ab.
    private val gpsListener = DetachableLocationListener { onLocation(it) }
    private val networkListener = DetachableLocationListener { onLocation(it) }

    private val headingListener = object : HeadingListener {
        override fun onHeading(heading: Float) {
            // Der Sensor meldet viele Male je Sekunde: Pfeil und Karte nur bei sichtbarer Änderung neu zeichnen.
            val shown = arrowHeading
            if (shown == null || abs(MapRotation.angleDiff(shown.toDouble(), heading.toDouble())) >= ARROW_STEP_DEG) {
                arrowHeading = heading
                showMarker()
            }
            val turns = following && MapRotation.isAuto(rotation)
            if (turns && abs(MapRotation.angleDiff(camera.bearingTarget(), heading.toDouble())) >= MAP_STEP_DEG) {
                camera.turnTo(heading.toDouble())
            }
        }

        override fun onAccuracy(status: Int) = Unit
    }

    override fun connect(rotation: RotationMode, onRotationChanged: (RotationMode) -> Unit, onFollowingChanged: (Boolean) -> Unit) {
        this.rotation = rotation
        this.onRotationChanged = onRotationChanged
        this.onFollowingChanged = onFollowingChanged
    }

    /** Die Karte steht (MapsforgeEngine.showMap): ab jetzt darf der Standort eingeschaltet werden. */
    internal fun attach() {
        attached = true
    }

    override val isAttached: Boolean get() = attached

    override fun setEnabled(enabled: Boolean, staleAfterMs: Long) {
        this.staleAfterMs = staleAfterMs
        if (this.enabled != enabled) {
            this.enabled = enabled
            if (!enabled) stopFollowing()
        }
        updateFeed()
        showMarker()
    }

    override fun setStarted(started: Boolean) {
        this.started = started
        updateFeed()
        showMarker() // nach einer Pause im Hintergrund kann die Position veraltet sein
    }

    /** Standortdienst und Richtung an- oder abmelden; danach die Richtungsquelle passend setzen ([MapRotation.headingSource]). */
    @SuppressLint("MissingPermission") // nur mit erteilter Erlaubnis eingeschaltet (LocationController); sonst SecurityException → kein Anbieter
    private fun updateFeed() {
        val want = enabled && started
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        // Auch bei geänderter Erlaubnis neu anmelden: der Systemdialog „genau“ kommt bei sichtbarer App, und ohne
        // neue Anmeldung bliebe es bei vergröberten Positionen und „Fahrtrichtung“ beim Kompass (Prüfer Runde 1).
        if (want != feeding || (want && fine != fineAtRequest)) {
            val manager = context.getSystemService(LocationManager::class.java)
            if (feeding) {
                manager?.removeUpdates(gpsListener)
                manager?.removeUpdates(networkListener)
                gpsFeed = false
            }
            if (want != feeding) {
                if (want) heading.addListener(headingListener) else heading.removeListener(headingListener)
                feeding = want
            }
            if (want) {
                fineAtRequest = fine
                gpsFeed = request(manager, LocationManager.GPS_PROVIDER, gpsListener) && fine
                request(manager, LocationManager.NETWORK_PROVIDER, networkListener)
                // Damit der Pfeil nicht erst mit dem ersten neuen Fix erscheint und das Folgen einen Kartenwechsel übersteht.
                if (last == null) manager?.newestLastKnownLocation()?.let(::show)
            }
        }
        heading.source = MapRotation.headingSource(rotation, courseFeed = gpsFeed)
    }

    @SuppressLint("MissingPermission")
    private fun request(manager: LocationManager?, provider: String, listener: LocationListener): Boolean = try {
        manager?.requestLocationUpdates(provider, UPDATE_INTERVAL_MS, 0f, listener, Looper.getMainLooper())
        manager != null
    } catch (e: IllegalArgumentException) { // Gerät ohne diesen Anbieter
        false
    } catch (e: SecurityException) {
        false
    }

    /**
     * Neue Position vom Standortdienst. GPS geht vor: eine Netzwerk-Position zählt nur, wenn seit [GPS_PRIORITY_NS]
     * kein GPS kam (sonst spränge der Pfeil zwischen beiden hin und her).
     */
    internal fun onLocation(location: Location) {
        val gps = location.provider == LocationManager.GPS_PROVIDER
        val lastGps = lastGpsNanos
        if (!gps && lastGps != null && location.elapsedRealtimeNanos - lastGps < GPS_PRIORITY_NS) return
        if (!valid(location)) return
        if (gps) {
            lastGpsNanos = location.elapsedRealtimeNanos
            heading.onLocation(location.toCourseFix())
        }
        show(location)
        // Ohne Folgen bleibt die Karte stehen; die Messzeile belegt das (follow_check.py: „Geste beendet Folgen“).
        if (following) camera.glideTo(LatLong(location.latitude, location.longitude)) else logCamera()
    }

    private fun show(location: Location) {
        if (!valid(location)) return
        last = location
        onFix(location)
        showMarker()
    }

    /** Mock-Anbieter können beliebige Zahlen liefern; Mapsforge wirft bei Koordinaten außerhalb der Erde. */
    private fun valid(location: Location) = location.latitude in -90.0..90.0 && location.longitude in -180.0..180.0

    /** Pfeil neu setzen und, solange die Position frisch ist, den Zeitpunkt vormerken, ab dem sie grau wird. */
    private fun showMarker() {
        handler.removeCallbacks(staleCheck)
        val l = last
        if (!enabled || l == null) {
            overlay.marker = null
            return
        }
        val ageMs = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000
        val stale = ageMs > staleAfterMs
        overlay.marker = LocationOverlay.Marker(l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else null, arrowHeading, stale)
        if (!stale && feeding) handler.postDelayed(staleCheck, staleAfterMs - ageMs + 100)
    }

    /**
     * Folgen einschalten: weit herausgezoomt auf Wanderansicht, „Norden oben“ dreht zurück, die Mitte gleitet zur
     * letzten Position. Ohne Position bleibt die Mitte, bis die erste kommt.
     */
    override fun follow() {
        if (!enabled) return
        stopFling() // sonst zieht der Schwung eines Wischers die Karte nach dem Gleiten wieder weg
        setFollowing(true)
        LocationState.followZoom(position.zoomLevel - zoomOffset())?.let { position.setZoomLevel(mapsforgeZoom(it), true) }
        MapRotation.bearingOnSwitch(rotation)?.let(camera::turnTo)
        // „Fahrtrichtung“/„Kompass“: sofort auf die bekannte Richtung, nicht erst mit der nächsten Meldung (≈ 1 s beim
        // GPS-Kurs). Nur eine Richtung der aktuellen Quelle — nach dem Wechsel auf den Kurs wartet die Karte (PR #28).
        if (MapRotation.isAuto(rotation)) heading.currentHeading?.let { camera.turnTo(it.toDouble()) }
        last?.let { camera.glideTo(LatLong(it.latitude, it.longitude)) }
    }

    private fun mapsforgeZoom(appZoom: Double): Byte =
        (appZoom + zoomOffset()).roundToInt().coerceIn(position.zoomLevelMin.toInt(), position.zoomLevelMax.toInt()).toByte()

    /**
     * Wie bei MapLibre: Folgt die Karte nicht, schalten „Fahrtrichtung“/„Kompass“ das Folgen ein und „Norden oben“
     * dreht zurück. Folgt sie, dreht die nächste Richtung die Karte (bzw. „Norden oben“ dreht zurück).
     */
    override fun setRotation(mode: RotationMode) {
        applyMode(mode)
        if (enabled && !following && MapRotation.isAuto(mode)) follow() else MapRotation.bearingOnSwitch(mode)?.let(camera::turnTo)
    }

    private fun applyMode(mode: RotationMode) {
        if (rotation == mode) return
        rotation = mode
        updateFeed()
        onRotationChanged(mode)
    }

    override fun onCameraNorthUp() {
        if (rotation == RotationMode.FREE) applyMode(RotationMode.NORTH_UP)
    }

    override fun stopFollowing() {
        if (!following) return
        camera.cancel()
        setFollowing(false)
    }

    /** Der Nutzer verschiebt die Karte: das Folgen endet sofort, auch mitten im Gleiten. */
    internal fun onPanGesture() = stopFollowing()

    /** Zwei-Finger-Drehung: ab jetzt „frei gedreht“; die Position folgt weiter, nur die Drehung gehört dem Nutzer. */
    internal fun onRotateGesture() {
        camera.cancelTurn()
        applyMode(MapRotation.onRotateGesture())
    }

    /** Finger wieder oben: nach dem Zoomen um zwei Finger liegt die Position neben der Mitte — beim Folgen zurückholen. */
    internal fun onTouchEnd() {
        if (following) last?.let { camera.glideTo(LatLong(it.latitude, it.longitude)) }
    }

    private fun setFollowing(value: Boolean) {
        if (following == value) return
        following = value
        if (measuring()) Log.i(TAG, if (value) "Folgen an" else "Folgen aus")
        onFollowingChanged(value)
    }

    /**
     * Beim Abbau der Kartenansicht: Standortdienst und Sensor abmelden, nichts läuft nach. Die Zuhörer vergessen
     * dieses Objekt, weil LocationManager sie noch eine Weile festhält ([DetachableLocationListener]).
     */
    internal fun release() {
        enabled = false
        updateFeed()
        gpsListener.detach()
        networkListener.detach()
        camera.cancel()
        handler.removeCallbacksAndMessages(null)
    }

    private fun requestFrame() {
        handler.postDelayed(frame, LocationCamera.FRAME_MS)
    }

    /**
     * Messzeilen nur im Debug-Build und nur auf Anforderung (`adb shell setprop log.tag.TsFollow VERBOSE`, setzt
     * follow_check.py): Die Kartenmitte ist beim Folgen der Standort und gehört nicht dauernd ins Log des Handys —
     * dort läuft derselbe Debug-Build (/code-review PR #42).
     */
    private fun measuring() = BuildConfig.DEBUG && Log.isLoggable(TAG, Log.VERBOSE)

    /**
     * Messzeile für `tools/container/follow_check.py` ([measuring]), sobald die Kamera nach einer Fahrt ruht, und
     * ohne Folgen je Position: Mitte, Zoomstufe, Weltbreite in Bildpunkten, Drehung, Folgen und Drehmodus — aus der
     * Kartenansicht gelesen.
     */
    private fun logCamera() {
        if (!measuring()) return
        val center = position.center
        val worldPx = MercatorProjection.getMapSize(position.zoomLevel, tileSize)
        Log.i(
            TAG,
            String.format(
                Locale.ROOT, "Kamera %.7f %.7f zoom %d welt %d peilung %.2f folgen %b modus %s",
                center.latitude, center.longitude, position.zoomLevel.toInt(), worldPx, camera.bearing(), following, rotation.name,
            ),
        )
    }

    override fun lastFixNanos(): Long? = shown()?.elapsedRealtimeNanos

    override fun lastPosition(): GeoPoint? = shown()?.let { GeoPoint(it.latitude, it.longitude) }

    override fun lastLocation(): Location? = shown()

    override fun lastFix(): LocationFix? = shown()?.let {
        LocationFix(GeoPoint(it.latitude, it.longitude), if (it.hasAccuracy()) it.accuracy else null, it.time)
    }

    /** Wie bei MapLibre: ausgeschaltet gibt es keine Position. */
    private fun shown(): Location? = last.takeIf { enabled }

    companion object {
        private const val TAG = "TsFollow"
        private const val UPDATE_INTERVAL_MS = 1_000L
        private const val GPS_PRIORITY_NS = 10_000_000_000L

        /** Der Pfeil wird erst ab dieser Änderung der Richtung neu gezeichnet. */
        const val ARROW_STEP_DEG = 2.0

        /** Die Karte dreht erst ab dieser Abweichung nach (jede Drehung zeichnet die ganze Karte neu). */
        const val MAP_STEP_DEG = 1.0
    }
}

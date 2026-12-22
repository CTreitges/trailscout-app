package de.ctreitges.locuscraft.map

import android.content.Context
import android.location.LocationManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Karte und Kamera der Kartenansicht: Offline-Karte laden (mit Sprung aufs Kartengebiet) und zu Track, Stelle oder
 * Koordinaten gleiten. Aus MainActivity herausgelöst (Todo 01a23197-02b7); zeichnet nicht selbst, sondern sagt es dem
 * Kartenmotor ([MapEngine]).
 */
class MapCamera(
    private val context: Context,
    private val map: MapEngine,
    private val location: LocationController,
) {
    /** Die gezeigte Karte, null = keine. */
    var shown by mutableStateOf<MapSource?>(null)
        private set

    /** Gebiet der gezeigten Karte (PMTiles- bzw. Mapsforge-Kopf), null = unbekannt. */
    val bounds: MapBounds? get() = shown?.bounds

    /**
     * Lädt diese Karte; mit [moveCamera] springt die Karte auf ihr Gebiet, wenn die Ansicht nicht schon darin liegt
     * (Regel: [MapSwitch.camera]). [restore] = Kamera des vorigen Kartenmotors (Wechsel PMTiles ↔ OpenAndroMaps); sie
     * gilt zuerst, die Sprung-Regel danach. Die erste Karte nach einem Kaltstart ([moveCamera] ohne [restore]) geht
     * dort auf, wo der Nutzer zuletzt war ([MapSwitch.startView]).
     */
    fun showMap(source: MapSource, moveCamera: Boolean, restore: MapPosition? = null) {
        val bounds = source.bounds
        val coldStart = firstMap && moveCamera && restore == null
        firstMap = false
        loaded = false
        map.showMap(
            source,
            onMapLoaded = {
                restore?.let(map::setPosition)
                val start = if (coldStart && !location.following) startView(bounds) else null
                when {
                    start?.center != null -> map.moveTo(start.center, start.zoom)
                    moveCamera && bounds != null -> jumpToMapArea(bounds)
                }
                loaded = true
            },
            onReady = { location.syncLocation() },
        )
        shown = source
    }

    /** Noch keine Karte gezeigt, seit es diese Ansicht gibt. */
    private var firstMap = true

    /** Die Karte steht, ihre Kamera ist gültig (vorher steht MapLibre auf 0°/0°). */
    private var loaded = false

    private fun startView(bounds: MapBounds?): MapPosition? {
        val last = context.getSystemService(LocationManager::class.java)?.newestLastKnownLocation()
        return MapSwitch.startView(bounds, LastMapView.load(context), last?.let { GeoPoint(it.latitude, it.longitude) }, LocationState.FOLLOW_ZOOM)
    }

    /** Mitte und Zoom für den nächsten Start merken (App geht in den Hintergrund). */
    fun saveView() {
        if (loaded) map.position()?.let { LastMapView.save(context, it) }
    }

    /**
     * Nach Kartenwechsel oder Import: auf das Gebiet der Karte springen, wenn [MapSwitch.camera] es verlangt. Läuft in
     * `onMapLoaded`: bei MapLibre ist die Kamera erst dann gültig — und nur, weil `MapLibreEngine` seinen eigenen
     * `getMapAsync`-Rückruf im Konstruktor vor dem von `showMap` anmeldet (Review PR #39).
     */
    private fun jumpToMapArea(bounds: MapBounds) {
        val metrics = context.resources.displayMetrics
        // Beim Kaltstart kann die Kartenansicht noch ohne Größe sein; dann zählt der Bildschirm.
        val widthPx = map.view.width.takeIf { it > 0 } ?: metrics.widthPixels
        val heightPx = map.view.height.takeIf { it > 0 } ?: metrics.heightPixels
        val position = map.position() ?: return
        val view = CameraView(
            center = position.center ?: GeoPoint(0.0, 0.0),
            zoom = position.zoom,
            widthDp = widthPx / metrics.density.toDouble(),
            heightDp = heightPx / metrics.density.toDouble(),
        )
        val jump = MapSwitch.camera(bounds, view, location.following, location.mapLocation.lastPosition()) as? SwitchCamera.Jump ?: return
        if (jump.stopFollowing) location.stopFollowing()
        map.moveTo(jump.center, jump.zoom)
        location.mapLocation.onCameraNorthUp()
    }

    /** Zu einer Stelle gleiten (Koordinaten, Suchtreffer, Stelle im Höhenprofil); Folgen endet, sonst zöge der Standort sie zurück. */
    fun jumpTo(point: GeoPoint, zoom: Double = JUMP_ZOOM) {
        location.stopFollowing()
        map.easeTo(point, zoom, CAMERA_ANIMATION_MS)
    }

    /** Linie ganz ins Bild holen; ein einzelner Punkt mit [JUMP_ZOOM]. Ohne Punkte geschieht nichts. */
    fun showAll(points: List<GeoPoint>) {
        val distinct = points.distinct()
        if (distinct.isEmpty()) return
        if (distinct.size < 2) {
            jumpTo(distinct[0])
            return
        }
        location.stopFollowing()
        map.easeToAll(distinct, (CAMERA_PADDING_DP * context.resources.displayMetrics.density).toInt(), CAMERA_ANIMATION_MS)
    }

    companion object {
        const val CAMERA_PADDING_DP = 48
        const val CAMERA_ANIMATION_MS = 600
        /** Eigener Punkt: näher als [JUMP_ZOOM], sonst verdeckt ein neuerer Punkt wenige Meter daneben sein Symbol (PointOverlay). */
        const val POINT_ZOOM = 18.0
        const val JUMP_ZOOM = 16.0 // einzelner Punkt bzw. eingegebene Koordinaten: Wegebene
    }
}

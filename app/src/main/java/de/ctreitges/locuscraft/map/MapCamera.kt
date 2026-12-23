package de.ctreitges.locuscraft.map

import android.content.Context
import android.location.LocationManager
import android.os.Bundle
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
        // Lädt die vorige Karte noch, gilt ihr Auftrag mit: MapLibre verwirft deren Rückruf.
        val before = waiting
        waiting = Placement(
            source.bounds,
            restore = restore ?: before?.restore,
            moveCamera = moveCamera || before?.moveCamera == true,
            coldStart = restore == null && (before?.coldStart ?: (moveCamera && !placed)),
        )
        ready = false
        map.showMap(source, onMapLoaded = ::place, onReady = {
            location.syncLocation()
            ready = true
        })
        shown = source
    }

    /** Die gezeigte Karte steht samt Standort-Anzeige: Ihr Laden verschiebt die Kamera nicht mehr. */
    var ready by mutableStateOf(false)
        private set

    /** Wo eine ganze Linie liegen soll, frei von Leiste und Knöpfen (der Kartenbildschirm meldet es); null = noch nicht gemessen. */
    var lineArea: MapArea? = null

    /** Die Karte steht: Kamera nach dem wartenden Auftrag setzen. Ein zweiter Rückruf findet keinen mehr vor. */
    private fun place() {
        val task = waiting ?: return
        task.restore?.let(map::setPosition)
        val start = if (task.coldStart && !location.following) startView(task.bounds) else null
        when {
            start?.center != null -> map.moveTo(start.center, start.zoom)
            task.moveCamera && task.bounds != null -> jumpToMapArea(task.bounds)
        }
        waiting = null
        placed = true
    }

    /** Was mit der Kamera geschieht, sobald die Karte steht. */
    private class Placement(val bounds: MapBounds?, val restore: MapPosition?, val moveCamera: Boolean, val coldStart: Boolean)

    /** Auftrag der Karte, die noch lädt; null = keine lädt. */
    private var waiting: Placement? = null

    /** Schon einmal stand eine Karte: Die Kamera ist gültig (vorher steht sie auf 0°/0°). */
    private var placed = false

    /** Die Karte steht, ihre Kamera ist aktuell. */
    val loaded: Boolean get() = placed && waiting == null

    /** Lage aus dem Bundle, auch wenn MapLibre sie selbst herstellt: [saveState] reicht sie weiter, solange die Karte lädt. */
    private var handedOn: MapPosition? = null

    /**
     * Erste Karte beim Aufbau der Activity, [saved] wie von [saveState]. Nach dem Wechsel der Kartenart gilt die Kamera
     * des vorigen Motors, dann die Sprung-Regel. Nach dem Drehen stellt MapLibre die Kamera selbst her, Mapsforge bekommt
     * sie von hier. Kam die Karte zuvor nicht mehr zum Laden, holt der Aufbau nach, was dort noch ausstand.
     */
    fun open(source: MapSource, saved: Bundle?) {
        val savedKind = saved?.getString(KEY_ENGINE)
        val switched = savedKind != null && savedKind != map.kind.name
        val unplaced = saved?.getBoolean(KEY_UNPLACED) ?: false
        handedOn = saved?.getDoubleArray(KEY_CAMERA)?.let(::positionFrom)
        showMap(
            source,
            moveCamera = saved == null || switched || saved.getBoolean(KEY_MOVE),
            restore = handedOn.takeIf { switched || unplaced || map.kind == MapKind.MAPSFORGE },
        )
    }

    /**
     * Kamera für den Neuaufbau sichern ([open]); solange die Karte lädt, das, was sie noch zeigen soll. Steht das
     * Fadenkreuz, gilt seine Stelle ([crosshair]) statt der Mitte: Die Karte kann noch unterwegs dorthin sein.
     */
    fun saveState(out: Bundle, crosshair: GeoPoint? = null) {
        val task = waiting
        out.putString(KEY_ENGINE, map.kind.name)
        out.putBoolean(KEY_UNPLACED, task != null || crosshair != null)
        out.putBoolean(KEY_MOVE, task?.moveCamera ?: false)
        val view = (if (task != null && !placed) task.restore ?: handedOn else map.position()) ?: return
        (crosshair ?: view.center)?.let { out.putDoubleArray(KEY_CAMERA, doubleArrayOf(it.lat, it.lon, view.zoom, view.bearing)) }
    }

    private fun positionFrom(values: DoubleArray): MapPosition? =
        if (values.size == 4) MapPosition(GeoPoint(values[0], values[1]), values[2], values[3]) else null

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

    /** Linie ganz ins Bild holen, höchstens bis Zoom [closest]; ein einzelner Punkt mit [JUMP_ZOOM]. Ohne Punkte geschieht nichts. */
    fun showAll(points: List<GeoPoint>, closest: Double = JUMP_ZOOM) {
        val distinct = points.distinct()
        if (distinct.isEmpty()) return
        if (distinct.size < 2) {
            jumpTo(distinct[0])
            return
        }
        location.stopFollowing()
        map.easeToAll(distinct, { lineArea ?: insideEdges() }, closest, CAMERA_ANIMATION_MS)
    }

    private fun insideEdges(): MapArea {
        val edge = (CAMERA_PADDING_DP * context.resources.displayMetrics.density).toInt()
        return MapArea(edge, edge, map.view.width - edge, map.view.height - edge)
    }

    companion object {
        const val KEY_ENGINE = "map.engine"
        const val KEY_CAMERA = "map.camera"

        /** Die Karte lud beim Sichern noch oder glitt noch zum Fadenkreuz; [KEY_MOVE]: danach sollte sie nach der Sprung-Regel springen. */
        const val KEY_UNPLACED = "map.unplaced"
        const val KEY_MOVE = "map.move"
        const val CAMERA_PADDING_DP = 48
        const val CAMERA_ANIMATION_MS = 600
        /** Eigener Punkt: näher als [JUMP_ZOOM], sonst verdeckt ein neuerer Punkt wenige Meter daneben sein Symbol (PointOverlay). */
        const val POINT_ZOOM = 18.0
        const val JUMP_ZOOM = 16.0 // einzelner Punkt bzw. eingegebene Koordinaten: Wegebene
    }
}

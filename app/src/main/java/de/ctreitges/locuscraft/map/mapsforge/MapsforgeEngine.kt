package de.ctreitges.locuscraft.map.mapsforge

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.View
import androidx.annotation.StringRes
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.location.CompassHeadingSensor
import de.ctreitges.locuscraft.location.CompassSensor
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
import de.ctreitges.locuscraft.map.ScaleReporter
import de.ctreitges.locuscraft.map.VisibleBox
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.track.GeoPoint
import org.mapsforge.core.graphics.Canvas
import org.mapsforge.core.model.Dimension
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.Rotation
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.util.AndroidUtil
import org.mapsforge.map.datastore.MultiMapDataStore
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.view.InputListener
import java.io.File
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * [MapEngine] mit Mapsforge 0.25 für die OpenAndroMaps-Karte (Goal 2026-12-08-trailscout-mapsforge, Teil 2): alle
 * `.map`-Teile zusammen als eine Karte ([MultiMapDataStore], Policy [POLICY]), Stil Elevate oder eingebaut
 * ([MapsforgeTheme]), Kachel-Cache je Karte und Stil. Eigene Ebenen ([MapsforgeLayers], Teil 3) liegen zwischen
 * Grundkarte und Tipp-Ebene, darüber der Standort ([MapsforgeLocation], Teil 4).
 *
 * Zoom: Die App rechnet in MapLibre-Zoom (Welt = 512 dp · 2^z); Mapsforge-Kacheln sind 256 dp groß, darum liegt
 * Mapsforge um [zoomOffset] (≈ 1) höher. Mapsforge zoomt in ganzen Stufen (Parameters.FRACTIONAL_ZOOM aus).
 * Drehung: Mapsforge dreht das Kartenbild im Uhrzeigersinn um `degrees`, MapLibre-Peilung = −degrees.
 */
// Context7: Mapsforge (/mapsforge/mapsforge, 0.25.0) — Integration.md, Getting-Started-Android-App.md; Signaturen aus
// mapsforge-map(-android)-0.25.0-sources.jar: MultiMapDataStore(DataPolicy).addMapDataStore, TileRendererLayer
// (als SafeTileLayer nachgebaut, siehe dort), AndroidUtil.createTileCache(Context, File, String, int,
// float, double, boolean), MapViewPosition.animateTo/setZoom/setMapPosition, MapView.addInputListener, Layer.onTap/onLongPress.
class MapsforgeEngine(
    private val activity: Context,
    iconSizePx: Int,
    plannerHitPx: Float,
    /** Der Kartenstil lässt sich nicht laden (UI-Thread, einmal je gezeigter Karte). */
    private val onStyleFailed: (Throwable) -> Unit = {},
) : MapEngine {
    private val mapView: GestureMapView
    private var renderer: SafeTileLayer? = null
    private var tapListener: MapTapListener? = null
    private val frameTimer = FrameTimer()
    private var styleFailureShown = false
    private val rotateListeners = mutableListOf<() -> Unit>()
    override val layers = MapsforgeLayers(activity, iconSizePx, plannerHitPx)
    override val location: MapsforgeLocation

    init {
        MapsforgeGraphics.init(activity.applicationContext as Application)
        mapView = GestureMapView(activity).apply {
            isClickable = true
            mapScaleBar.isVisible = false
            setBuiltInZoomControls(false)
            setZoomLevelMin(MIN_ZOOM_LEVEL)
        }
        // Größte Stufe wie bei MapLibre (MapZoom.MAX), in Mapsforge-Stufen; Pinch klemmt GestureMapView.
        mapView.setZoomLevelMax(mfZoom(MapZoom.MAX))
        val locationOverlay = LocationOverlay(activity.resources.displayMetrics.density)
        // Kompass-Sensor der App (geografisch Nord); ohne Sensor (Container) dreht nur der GPS-Kurs.
        val compass = CompassSensor(activity) { mapView.display?.rotation ?: Surface.ROTATION_0 }
        location = MapsforgeLocation(
            context = activity,
            position = mapView.model.mapViewPosition,
            overlay = locationOverlay,
            tileSize = mapView.model.displayModel.tileSize,
            pivot = { mapView.width / 2f to mapView.height / 2f },
            zoomOffset = { zoomOffset },
            sensor = if (compass.available) CompassHeadingSensor(compass::start, compass::stop) else null,
            onFix = { compass.setPosition(it.latitude, it.longitude, if (it.hasAltitude()) it.altitude else 0.0, it.time) },
            stopFling = { mapView.stopFling() },
        )
        mapView.onPan = location::onPanGesture
        mapView.onRotate = {
            location.onRotateGesture()
            rotateListeners.forEach { it() }
        }
        mapView.onTouchEnd = location::onTouchEnd
        // Von unten nach oben: Messbeginn, (Grundkarte aus showMap), Zwischenmarke, eigene Ebenen, Standort, Messende,
        // Tipp-Ebene.
        mapView.layerManager.layers.add(frameTimer.start)
        mapView.layerManager.layers.add(frameTimer.afterMap)
        layers.all.forEach { mapView.layerManager.layers.add(it) }
        mapView.layerManager.layers.add(locationOverlay)
        mapView.layerManager.layers.add(frameTimer.end)
        mapView.layerManager.layers.add(
            TapLayer(
                onTap = { point -> tapListener?.onTap(Tap(point)) ?: false },
                onLongPress = { point -> tapListener?.let { it.onLongPress(point); true } ?: false },
            ),
        )
        // Mapsforge dreht um einen festen Drehpunkt; ändert sich die Größe (Querformat, Fenster), sonst um die alte
        // Mitte (/code-review PR #40). Dann mit derselben Drehung um die neue Mitte.
        mapView.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val resized = right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop
            val degrees = mapView.mapRotation?.degrees ?: 0f
            if (resized && degrees != 0f) mapView.rotate(Rotation(degrees, (right - left) / 2f, (bottom - top) / 2f))
        }
    }

    override val kind = MapKind.MAPSFORGE
    override val view: View get() = mapView

    private val viewPosition get() = mapView.model.mapViewPosition

    /** Mapsforge-Zoom minus MapLibre-Zoom bei gleichem Maßstab: log2(512 dp / Kachelgröße in dp). */
    private val zoomOffset: Double
        get() {
            val density = activity.resources.displayMetrics.density
            return ln(MAPLIBRE_TILE_DP * density / mapView.model.displayModel.tileSize) / ln(2.0)
        }

    override fun showMap(source: MapSource, onMapLoaded: () -> Unit, onReady: () -> Unit) {
        val oam = requireNotNull(source as? MapSource.OpenAndroMaps) { "Mapsforge zeigt nur OpenAndroMaps, nicht ${source.kind}" }
        releaseMap()
        styleFailureShown = false
        val newStore = MultiMapDataStore(POLICY)
        for (file in oam.files) {
            // Ein kaputter Teil darf die übrigen nicht mitnehmen (Kopf geprüft beim Import, Datei kann später leiden).
            try {
                newStore.addMapDataStore(MapFile(file), false, false)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Teil nicht lesbar: ${file.name}", e)
            }
        }
        // Ein Ordner je Karte: Beim Drehen räumt die alte noch auf, während die neue schon Kacheln ablegt.
        val id = "${MapsforgeTheme.cacheId(oam)}-${System.nanoTime()}"
        removeOtherCaches(id)
        val newCache = AndroidUtil.createTileCache(
            activity, activity.cacheDir, id, mapView.model.displayModel.tileSize, 1f, mapView.model.frameBufferModel.overdrawFactor, false,
        )
        val layer = SafeTileLayer(
            newCache, newStore, viewPosition, AndroidGraphicFactory.INSTANCE, MapsforgeTheme.of(oam.theme, oam.look),
            hills = MapsforgeTheme.hills(oam.look, AndroidGraphicFactory.INSTANCE), prepareCanvas = ::drawPixelByPixel,
            onThemeError = ::onThemeError, onMemoryError = ::onMemoryError,
        )
        mapView.layerManager.layers.add(1, layer) // über dem Messbeginn, unter den eigenen Ebenen und der Tipp-Ebene
        renderer = layer
        Log.i(TAG, "Karte: ${oam.files.joinToString { it.name }}, Stil ${oam.theme?.name ?: "eingebaut"}, ${oam.look}, Cache $id")
        // Kein asynchrones Laden wie bei MapLibre; erst nach dem Layout ist die Größe der Ansicht bekannt.
        mapView.post {
            onMapLoaded()
            // Erst jetzt, wie bei MapLibre: Sonst schaltet onResume das Folgen vor der gemerkten Lage ein (MapRebuildOrderTest).
            location.attach()
            onReady()
        }
    }

    /**
     * Kacheln Bildpunkt für Bildpunkt malen: Mapsforge verwendet alte Kachelbilder im ganzen Prozess wieder
     * (`AndroidTileBitmap.reusableTileBitmaps`). Nach geänderter Anzeigegröße tragen sie noch die alte Dichte, und
     * Android malte sie danach vergrößert oder verkleinert (Abnahme F25, DisplaySizeTest). Vor jedem Bild, denn
     * `AndroidCanvas.setBitmap` setzt die Dichte der Leinwand zurück.
     */
    private fun drawPixelByPixel(canvas: Canvas) {
        AndroidGraphicFactory.getCanvas(canvas).density = Bitmap.DENSITY_NONE
    }

    /** Speicherfehler in einem Karten-Thread: ins Log, und kurz darauf neu zeichnen (die Kachel fehlt bis dahin). */
    private fun onMemoryError(e: OutOfMemoryError) {
        Log.e(TAG, "Speicher knapp, Kacheln im Speicher freigegeben", e)
        mapView.postDelayed({ renderer?.requestRedraw() }, SafeTileLayer.RETRY_DELAY_MS)
    }

    /** Der Kartenstil ließ sich nicht laden; [SafeTileLayer] versucht es nach einer Pause erneut. */
    private fun onThemeError(cause: Throwable) {
        Log.e(TAG, "Kartenstil nicht geladen", cause)
        mapView.post {
            if (!styleFailureShown) onStyleFailed(cause)
            styleFailureShown = true
        }
    }

    /** Vorige Karte freigeben: Ebene entfernen; Threads, Kacheln und offene Dateien räumt [SafeTileLayer.onDestroy] weg. */
    private fun releaseMap() {
        renderer?.let {
            mapView.layerManager.layers.remove(it)
            it.onDestroy()
        }
        renderer = null
    }

    /** Kachel-Caches anderer Karten oder Stile (Prozess beendet, bevor er aufräumen konnte) löschen: Platz bleibt begrenzt. */
    private fun removeOtherCaches(keep: String) {
        val stale = activity.cacheDir.listFiles { f -> f.isDirectory && f.name.startsWith(MapsforgeTheme.CACHE_PREFIX) && f.name != keep }
        if (stale.isNullOrEmpty()) return
        // Tausende Kachel-Dateien: nicht im UI-Thread löschen (/code-review PR #40).
        Thread({ stale.forEach { it.deleteRecursively() } }, "oam-cache-cleanup").start()
    }

    override fun position(): MapPosition? {
        val p = viewPosition.mapPosition ?: return null
        val center = p.latLong?.let { GeoPoint(it.latitude, it.longitude) }
        return MapPosition(center, p.zoomLevel - zoomOffset, bearingOf(mapView.mapRotation))
    }

    /** Mit der Zoomstufe, zu der die Karte unterwegs ist: `scaleFactor` hinkt beim Gleiten nach. */
    override fun visibleBox(): GeoBox? {
        val position = viewPosition.mapPosition ?: return null
        val center = position.latLong ?: return null
        val worldPx = mapView.model.displayModel.tileSize * 2.0.pow(position.zoomLevel.toDouble())
        return VisibleBox.of(GeoPoint(center.latitude, center.longitude), mapView.width, mapView.height, bearingOf(mapView.mapRotation), worldPx)
    }

    override fun moveTo(center: GeoPoint, zoom: Double) {
        setPosition(MapPosition(center, zoom, 0.0))
    }

    override fun setPosition(position: MapPosition) {
        val center = position.center ?: return
        viewPosition.place(
            org.mapsforge.core.model.MapPosition(LatLong(center.lat, center.lon), mfZoom(position.zoom).toDouble(), rotationOf(position.bearing)),
            gliding = SystemClock.uptimeMillis() < glideEnd,
        )
        // Vor dem ersten Layout ist die Breite 0: Drehpunkt wäre die Ecke, und onSizeChanged korrigiert ihn dann nicht
        // (Prüfer Runde 1). Nach dem Layout mit der Bildmitte noch einmal drehen.
        if (mapView.width == 0 && position.bearing != 0.0) mapView.post { mapView.rotate(rotationOf(position.bearing)) }
    }

    override fun easeTo(point: GeoPoint, zoom: Double, durationMs: Int) {
        // Dauer bestimmt Mapsforge selbst (Gleichstand der Funktion, nicht der Flüssigkeit — ADR 0004).
        mapView.post {
            glideTo(LatLong(point.lat, point.lon), mfZoom(zoom))
        }
    }

    override fun easeToAll(points: List<GeoPoint>, area: () -> MapArea, closest: Double, durationMs: Int) {
        mapView.post {
            val view = LineFit.view(
                points, area(), mapView.width, mapView.height, bearingOf(mapView.mapRotation),
                worldPx = mapView.model.displayModel.tileSize.toDouble(),
                zooms = viewPosition.zoomLevelMin.toDouble()..mfZoom(closest).toDouble(),
                wholeSteps = true,
            )
            glideTo(LatLong(view.center.lat, view.center.lon), view.zoom.toInt().toByte())
        }
    }

    private fun glideTo(target: LatLong, zoom: Byte) {
        glideEnd = SystemClock.uptimeMillis() + GLIDE_MS
        viewPosition.easeTo(target, zoom)
    }

    /** Bis dahin kann die letzte Gleitbewegung noch laufen (`uptimeMillis`); Mapsforge verrät es nicht. */
    private var glideEnd = 0L

    override fun zoomBy(steps: Int) = viewPosition.zoomBy(steps)

    override fun onMetersPerPixelChanged(listener: (Double) -> Unit) {
        fun current(): Double? = viewPosition.center?.let {
            // Maßstab der laufenden Vergrößerung (scaleFactor), nicht der Zoomstufe: passt auch mitten im Zoomen.
            MapScale.metersPerPixel(it.latitude, viewPosition.scaleFactor * mapView.model.displayModel.tileSize)
        }
        current()?.let(listener)
        val reporter = ScaleReporter { now -> mapView.post { listener(now) } }
        viewPosition.addObserver { current()?.let(reporter::report) }
    }

    override fun onBearingChanged(listener: (Float) -> Unit) {
        var last = bearingOf(mapView.mapRotation).toFloat()
        listener(last)
        // Beobachter laufen auch im Animations-Thread: nur bei Änderung, und dann auf dem UI-Thread melden.
        viewPosition.addObserver {
            val now = bearingOf(mapView.mapRotation).toFloat()
            if (now != last) {
                last = now
                mapView.post { listener(now) }
            }
        }
    }

    override fun onUserGesture(listener: () -> Unit) {
        // MapView meldet Verschieben und Zoomen nur aus der Gestenerkennung, nicht bei Kamerafahrten der App; die
        // Zwei-Finger-Drehung meldet GestureMapView.
        mapView.addInputListener(object : InputListener {
            override fun onMoveEvent() = listener()
            override fun onZoomEvent() = listener()
        })
        rotateListeners += listener
    }

    override fun setTapListener(listener: MapTapListener) {
        tapListener = listener
    }

    /** Treffer bei der Zoomstufe des Tippens; Mapsforge liefert die Stelle schon drehkorrigiert. */
    private inner class Tap(override val point: GeoPoint) : MapTap {
        private val mapSizePx = MercatorProjection.getMapSize(viewPosition.zoomLevel, mapView.model.displayModel.tileSize).toDouble()
        override fun plannerPointIndex(): Int? = layers.plannerPointIndexAt(point, mapSizePx)
        override fun pointId(): Long? = layers.pointIdAt(point, mapSizePx, (mapView.mapRotation?.degrees ?: 0f).toDouble())
    }

    override suspend fun image(source: MapSource, region: GeoBox): MapImage? =
        (source as? MapSource.OpenAndroMaps)?.let { MapsforgeSnapshot.image(activity, it, region) }

    private fun mfZoom(appZoom: Double): Byte =
        (appZoom + zoomOffset).roundToInt().coerceIn(viewPosition.zoomLevelMin.toInt(), viewPosition.zoomLevelMax.toInt()).toByte()

    private fun rotationOf(bearing: Double) =
        Rotation((-bearing).toFloat(), mapView.width / 2f, mapView.height / 2f)

    private fun bearingOf(rotation: Rotation?): Double {
        val degrees = rotation?.degrees ?: 0f
        return ((-degrees % 360f) + 360f) % 360.0
    }

    // Lebenszyklus: Mapsforge braucht nur das Freigeben am Ende.
    override fun onStart() = Unit
    override fun onResume() = Unit
    override fun onPause() = Unit
    override fun onStop() = Unit
    override fun onLowMemory() = Unit
    override fun onSaveInstanceState(outState: Bundle) = Unit

    override fun onDestroy() {
        location.release()
        releaseMap()
        // Mitten im Vergrößern abgebaut, zeichnete der LayerManager sonst für immer weiter und hielte die alte Activity:
        // Er wartet auf das Ende der Fahrt, die niemand mehr beendet. Ohne Größe bekommt er kein neues Bild mehr.
        mapView.frameBuffer.setDimension(Dimension(0, 0))
        mapView.destroyAll()
    }

    companion object {
        private const val TAG = "TsMapsforge"

        /** Meldung, wenn der Stil nicht zu laden ist: zu wenig Speicher geht vorbei, eine kaputte Datei nicht. */
        @StringRes
        fun styleErrorText(cause: Throwable): Int =
            if (cause is OutOfMemoryError) R.string.view_style_no_memory else R.string.view_style_broken

        /**
         * Überlappende Teile (Germany-North/-Mid/-South überlappen sich um ≈ 0,4–1,5°): doppelte Wege und Namen nur
         * einmal zeichnen. An der Teilgrenze North/Mid mit RETURN_ALL verglichen, siehe PR #40 („Policy“).
         */
        val POLICY = MultiMapDataStore.DataPolicy.DEDUPLICATE

        /** Mapsforge gleitet in 25 Schritten zu 15 ms; reichlich gerechnet für ein ausgelastetes Handy. */
        private const val GLIDE_MS = 1_000L
        private const val MAPLIBRE_TILE_DP = 512.0
        private const val MIN_ZOOM_LEVEL: Byte = 3
    }
}

/** `AndroidGraphicFactory` braucht die Application einmal je Prozess, vor der ersten MapView. */
internal object MapsforgeGraphics {
    private var done = false

    fun init(application: Application) {
        if (done) return
        AndroidGraphicFactory.createInstance(application)
        done = true
    }
}

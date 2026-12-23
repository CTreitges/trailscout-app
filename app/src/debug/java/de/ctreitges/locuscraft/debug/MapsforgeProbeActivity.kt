package de.ctreitges.locuscraft.debug

import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import de.ctreitges.locuscraft.map.mapsforge.LoadedSymbols
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.Rotation
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.util.AndroidUtil
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.datastore.MultiMapDataStore
import org.mapsforge.map.layer.renderer.TileRendererLayer
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import java.io.File

/**
 * Nur Debug-Build (Spike S1, Goal 2026-12-08-trailscout-mapsforge): nackte Mapsforge-Kartenansicht mit einer
 * OpenAndroMaps-Karte, um Bibliothek, Build und Darstellung im Container zu belegen, bevor die App sie nutzt.
 * Die Karte liegt im App-Ordner `Android/data/<paket>/files/oam/` (per adb dorthin kopiert, nie im APK).
 * Start nur per adb-Shell (Manifest: Berechtigung DUMP):
 * `adb shell am start -n de.ctreitges.locuscraft/.debug.MapsforgeProbeActivity --es map Germany-Mid.map`
 * Optional: `--ef lat 50.34 --ef lon 6.95 --ei zoom 14 --ef rotate 30`. Mehrere Karten zusammen (Teil 2, Messung an
 * einer Teilgrenze): `--es map Germany-North.map,Germany-Mid.map --es policy DEDUPLICATE` (Standard RETURN_ALL).
 * Messung E3 (Teil 5): `--ez bench true [--ef lat … --ef lon …]` misst Kachel-Renderzeiten ([MapsforgeBench]).
 */
// Context7: Mapsforge (/mapsforge/mapsforge, 0.25.0) — Integration.md, Beispiel GettingStarted.java
class MapsforgeProbeActivity : ComponentActivity() {
    private var mapView: MapView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra(EXTRA_BENCH, false)) {
            startBench()
            return
        }
        // Nur Dateinamen zählen: die Probe liest ausschließlich aus dem eigenen oam-Ordner.
        val names = (intent.getStringExtra(EXTRA_MAP) ?: DEFAULT_MAP).split(',').map { File(it.trim()).name }
        val files = names.map { File(getExternalFilesDir(MAP_FOLDER), it) }
        files.firstOrNull { !it.isFile }?.let {
            showText("Karte fehlt: ${it.path}")
            return
        }
        val policy = MultiMapDataStore.DataPolicy.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_POLICY) }
            ?: MultiMapDataStore.DataPolicy.RETURN_ALL
        val start = SystemClock.elapsedRealtime()
        AndroidGraphicFactory.createInstance(application)
        // Kaputte Karte (Review PR #39): Textbildschirm statt Absturz.
        val store = try {
            MultiMapDataStore(policy).apply { files.forEach { addMapDataStore(MapFile(it), false, false) } }
        } catch (e: RuntimeException) {
            showText("Karte nicht lesbar: ${e.message}")
            return
        }
        val view = MapView(this).also { mapView = it }
        view.mapScaleBar.isVisible = true
        val model = view.model
        val cache = AndroidUtil.createTileCache(
            this, CACHE_ID, model.displayModel.tileSize, 1f, model.frameBufferModel.overdrawFactor,
        )
        val layer = TileRendererLayer(cache, store, model.mapViewPosition, AndroidGraphicFactory.INSTANCE)
        layer.setXmlRenderTheme(MapsforgeThemes.DEFAULT)
        view.layerManager.layers.add(layer)
        // Werte außerhalb des Gültigen (Review PR #39) auf den Rand setzen statt abzustürzen.
        view.setCenter(LatLong(extra(EXTRA_LAT, DEFAULT_LAT).coerceIn(-85.0, 85.0), extra(EXTRA_LON, DEFAULT_LON).coerceIn(-180.0, 180.0)))
        view.setZoomLevel(intent.getIntExtra(EXTRA_ZOOM, DEFAULT_ZOOM).coerceIn(0, MAX_ZOOM).toByte())
        val degrees = intent.getFloatExtra(EXTRA_ROTATE, 0f)
        if (degrees != 0f) {
            // Drehpunkt ist die Bildmitte; die Größe steht erst nach dem Layout fest.
            view.post { view.rotate(Rotation(degrees, view.width / 2f, view.height / 2f)) }
        }
        setContentView(
            FrameLayout(this).apply {
                addView(view)
                addView(attribution(), attributionPlace())
            },
        )
        Log.i(TAG, "geöffnet: ${names.joinToString()}, ${files.sumOf { it.length() }} Bytes, $policy, Aufbau ${SystemClock.elapsedRealtime() - start} ms")
    }

    /** Messung E3 (Teil 5): Kachel-Renderzeiten mit der Karte der App, im Hintergrund; Ergebnis im Log (TsBench). */
    private fun startBench() {
        showText("Kachel-Messung läuft …")
        AndroidGraphicFactory.createInstance(application)
        val lat = extra(EXTRA_LAT, DEFAULT_LAT)
        val lon = extra(EXTRA_LON, DEFAULT_LON)
        Thread({ MapsforgeBench.run(applicationContext, lat, lon, listOf(12, 14, 16)) }, "mapsforge-bench").start()
    }

    private fun extra(key: String, fallback: Double): Double = intent.getFloatExtra(key, fallback.toFloat()).toDouble()

    private fun showText(text: String) {
        Log.w(TAG, text)
        setContentView(TextView(this).apply { textSize = 20f; setPadding(48, 160, 48, 48); this.text = text })
    }

    /** Quellenangabe: jedes Foto mit OAM-Darstellung trägt sie. */
    private fun attribution() = TextView(this).apply {
        text = ATTRIBUTION
        textSize = 12f
        setTextColor(Color.BLACK)
        setBackgroundColor(Color.argb(200, 255, 255, 255))
        setPadding(16, 8, 16, 8)
    }

    private fun attributionPlace() = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END,
    ).apply { bottomMargin = 160 }

    override fun onDestroy() {
        mapView?.destroyAll()
        LoadedSymbols.forget() // gibt keines frei, das ein Zeichen-Thread gerade malt
        super.onDestroy()
    }

    private companion object {
        const val TAG = "TsMapsforgeProbe"
        const val MAP_FOLDER = "oam"
        const val CACHE_ID = "mapsforge-probe"
        const val EXTRA_MAP = "map"
        const val EXTRA_LAT = "lat"
        const val EXTRA_LON = "lon"
        const val EXTRA_ZOOM = "zoom"
        const val EXTRA_ROTATE = "rotate"
        const val EXTRA_POLICY = "policy"
        const val EXTRA_BENCH = "bench"
        const val MAX_ZOOM = 22
        const val DEFAULT_MAP = "Germany-Mid.map"
        const val DEFAULT_LAT = 50.3356 // Nürburg
        const val DEFAULT_LON = 6.9475
        const val DEFAULT_ZOOM = 14
        const val ATTRIBUTION = "© OpenStreetMap-Mitwirkende · OpenAndroMaps"
    }
}

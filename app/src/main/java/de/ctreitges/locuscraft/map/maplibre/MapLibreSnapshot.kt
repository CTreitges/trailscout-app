package de.ctreitges.locuscraft.map.maplibre

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import de.ctreitges.locuscraft.map.MapImage
import de.ctreitges.locuscraft.map.MapKind
import de.ctreitges.locuscraft.map.OfflineStyle
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.share.ImagePoint
import de.ctreitges.locuscraft.share.TrackImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshot
import org.maplibre.android.snapshotter.MapSnapshotter
import java.io.File
import kotlin.coroutines.resume

/** Kartenbild eines Ausschnitts aus einer PMTiles-Karte, ohne sichtbare Kartenansicht („Track als Bild“, F35). */
// Context7: MapLibre Native Android — MapSnapshotter (Options.withRegion/withPixelRatio/withStyleBuilder, start mit
// SnapshotReadyCallback und ErrorHandler, nur auf dem UI-Thread, cancel() auf demselben Thread), MapSnapshot.pixelForLatLng.
object MapLibreSnapshot {
    /** null ohne Kartendatei, bei Fehler oder nach [SNAPSHOT_TIMEOUT_MS]. */
    suspend fun image(context: Context, file: File, region: GeoBox): MapImage? {
        val map = file.takeIf { it.isFile } ?: return null
        val styleJson = withContext(Dispatchers.IO) {
            context.assets.open(OfflineStyle.ASSET_PATH).bufferedReader().use { it.readText() }
        }
        val snapshot = withContext(Dispatchers.Main) {
            withTimeoutOrNull(SNAPSHOT_TIMEOUT_MS) {
                suspendCancellableCoroutine<MapSnapshot?> { cont ->
                    // Größe in Bildpunkten × Pixel-Verhältnis 2 = genau die Kartenfläche des Bildes.
                    val options = MapSnapshotter.Options(TrackImage.WIDTH / PIXEL_RATIO, TrackImage.MAP_HEIGHT / PIXEL_RATIO)
                        .withPixelRatio(PIXEL_RATIO.toFloat())
                        .withRegion(LatLngBounds.from(region.north, region.east, region.south, region.west))
                        .withStyleBuilder(Style.Builder().fromJson(OfflineStyle.forMap(styleJson, map.absolutePath)))
                        .withLogo(false)
                    val snapshotter = MapSnapshotter(context.applicationContext, options)
                    // Kotlin-Interfaces ohne „fun“: keine Lambda-Umwandlung, darum Objekte.
                    snapshotter.start(
                        object : MapSnapshotter.SnapshotReadyCallback {
                            override fun onSnapshotReady(snapshot: MapSnapshot) = cont.resume(snapshot)
                        },
                        object : MapSnapshotter.ErrorHandler {
                            override fun onError(error: String) {
                                Log.w(TAG, "Kartenbild fehlgeschlagen: $error")
                                cont.resume(null)
                            }
                        },
                    )
                    cont.invokeOnCancellation { Handler(Looper.getMainLooper()).post { snapshotter.cancel() } }
                }
            }
        } ?: return null
        return MapImage(snapshot.bitmap, MapKind.PMTILES) { lat, lon -> snapshot.pixelForLatLng(LatLng(lat, lon)).let { ImagePoint(it.x, it.y) } }
    }

    private const val TAG = "TrailScoutImage"
    private const val PIXEL_RATIO = 2
    private const val SNAPSHOT_TIMEOUT_MS = 15_000L
}

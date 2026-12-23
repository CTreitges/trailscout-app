package de.ctreitges.locuscraft.ui

import android.content.res.Resources
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.points.ParkingSpot
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.share.LocationShare
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.library.HiddenPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Was der Parkplatz von der Bibliothek braucht: anlegen und zusehen. Ändern oder löschen kann er nichts. */
interface ParkingPoints {
    /** Der Punkt, solange es ihn gibt; null = gelöscht. */
    fun point(id: Long): Flow<PointEntity?>

    /** Legt [point] in den Ordner [folderName]; liefert den Punkt mit seiner Nummer und den Ordner. */
    suspend fun add(point: PointEntity, folderName: String): Pair<PointEntity, FolderEntity?>
}

class RoomParkingPoints(private val lib: LibraryDao) : ParkingPoints {
    override fun point(id: Long): Flow<PointEntity?> =
        lib.observePoints().map { points -> points.firstOrNull { it.id == id } }.distinctUntilChanged()

    override suspend fun add(point: PointEntity, folderName: String): Pair<PointEntity, FolderEntity?> {
        val folderId = lib.folderFor(folderName)
        val stored = point.copy(folderId = folderId)
        return stored.copy(id = lib.insertPoint(stored)) to folderId?.let { lib.folder(it) }
    }
}

/** „Zum Auto“ nach der Regel von [RouteFromHere]; erst mit der Route schließen Seite und markiertes Ziel. */
internal fun routeToCar(
    car: PointEntity,
    here: GeoPoint,
    parking: ParkingController,
    coords: CoordinatesController,
    route: RouteFromHere,
    then: (GeoPoint) -> Unit,
) {
    val at = GeoPoint(car.lat, car.lon)
    route.start(at, here, inexactToo = true) {
        parking.close()
        coords.routed()
        then(at)
    }
}

/** Parkplatz: „Hier parke ich“ merkt einen normalen Punkt, „Auto abgeholt“ vergisst ihn; der Punkt bleibt. */
class ParkingController(
    private val resources: Resources,
    private val scope: CoroutineScope,
    private val spot: ParkingSpot,
    private val points: ParkingPoints,
    /** Der Ordner ist ausgeblendet: die Meldung mit „Einblenden“, statt [notice]. */
    private val onHidden: (HiddenPoint) -> Unit,
    /** Der Punkt steht in der Datenbank. */
    private val onSaved: (pointId: Long) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    var isOpen by mutableStateOf(false)
        private set

    /** Wo das Auto steht; null = nichts gemerkt oder (bis [ready]) noch nicht gelesen. */
    var car by mutableStateOf<PointEntity?>(null)
        private set

    /** Vorher weiß die Seite nicht, ob schon ein Parkplatz gemerkt ist, und bietet nichts an. */
    var ready by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set

    /** Meldung zum letzten Knopfdruck. */
    var notice by mutableStateOf<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        scope.launch {
            spot.pointIds.flatMapLatest { id -> if (id == null) flowOf(null) else points.point(id) }
                .collect { point ->
                    // In der Bibliothek gelöscht: kein Parkplatz mehr. Die Nummer bleibt gemerkt, denn „Rückgängig“ holt
                    // den Punkt mit ihr zurück; für einen anderen Punkt wird sie nie wieder vergeben.
                    car = point
                    ready = true
                }
        }
    }

    fun open() {
        notice = null
        isOpen = true
    }

    fun close() {
        isOpen = false
    }

    /** „Hier parke ich“. Ein zweiter Tipp legt keinen zweiten Punkt an. */
    fun park(here: GeoPoint) {
        if (!ready || saving || car != null) return
        saving = true
        notice = null
        scope.launch {
            try {
                val time = now()
                val name = resources.getString(R.string.parking_point_name, LocationShare.time(time))
                val point = PointRules.newPoint(here.lat, here.lon, name, time).copy(symbol = PointSymbol.PARKING.name)
                // Ganz oder gar nicht: Ein Abbruch dazwischen ließe einen Punkt zurück, von dem der Parkplatz nichts weiß.
                val (stored, folder) = withContext(NonCancellable) {
                    points.add(point, resources.getString(R.string.parking_folder)).also { spot.remember(it.first.id) }
                }
                car = stored
                onSaved(stored.id)
                if (folder != null && !folder.visible) {
                    onHidden(HiddenPoint(folder.id, stored.id, resources.getString(R.string.parking_saved_hidden, folder.name)))
                } else {
                    notice = resources.getString(R.string.parking_saved)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = resources.getString(R.string.parking_save_failed)
            } finally {
                saving = false
            }
        }
    }

    /** „Auto abgeholt“: nur vergessen. */
    fun collected() {
        if (car == null) return
        spot.forget()
        car = null
        notice = resources.getString(R.string.parking_collected_done)
    }

    fun saveState(outState: Bundle) = outState.putBoolean(KEY_OPEN, isOpen)

    fun restoreState(state: Bundle?) {
        isOpen = state?.getBoolean(KEY_OPEN) ?: false
    }

    private companion object {
        const val KEY_OPEN = "parking_open"
    }
}

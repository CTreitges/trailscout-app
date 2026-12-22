package de.ctreitges.locuscraft.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.coordinates.CoordinateStyle
import de.ctreitges.locuscraft.offline.IndexedPlaces
import de.ctreitges.locuscraft.offline.MapPlace
import de.ctreitges.locuscraft.offline.NearbyAccess
import de.ctreitges.locuscraft.offline.NearbyCoverage
import de.ctreitges.locuscraft.offline.NearbyKind
import de.ctreitges.locuscraft.offline.NearbyPlace
import de.ctreitges.locuscraft.offline.NearbyResult
import de.ctreitges.locuscraft.offline.PlaceKind
import de.ctreitges.locuscraft.offline.PlaceSearch
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.io.File

/**
 * Notfall-Seite: ob sie offen ist und was die Offline-Karten in der Nähe kennen. [readTargets] liest Rettungspunkte und
 * Defibrillatoren im Umkreis, [readPlaces] alle Orte; beide blockieren und laufen getrennt, weil die Ortsliste beim
 * ersten Mal Sekunden braucht.
 */
class EmergencyController(
    private val scope: CoroutineScope,
    private val maps: () -> List<File>,
    private val readTargets: (List<File>, GeoPoint) -> NearbyResult,
    private val readPlaces: (List<File>) -> IndexedPlaces,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    var isOpen by mutableStateOf(false)
        private set

    /** Meldung zum letzten Knopfdruck, z. B. wenn sich das Telefon nicht öffnen lässt. */
    @get:StringRes
    var notice by mutableStateOf<Int?>(null)

    /** Das letzte fertige Lesen der Ziele; für die Anzeige gilt nur [targetsFor]. */
    var targets by mutableStateOf<TargetsRead?>(null)
        private set
    private var placesRead by mutableStateOf<PlacesRead?>(null)

    /** Orte der jetzigen Karten; null = wird noch gelesen. Sie gelten überall, Entfernungen rechnet die Anzeige aus. */
    val places: IndexedPlaces?
        get() = placesRead?.takeIf { it.maps == mapVersions() }?.index
    private var readAt: GeoPoint? = null
    private var readMaps: List<MapVersion>? = null
    private var targetsJob: Job? = null
    private var placesJob: Job? = null

    fun open() {
        notice = null
        isOpen = true
    }

    fun close() {
        isOpen = false
        forget()
    }

    /**
     * Was die jetzigen Karten um [here] kennen; null = wird noch gelesen. Ein Ergebnis von einer anderen Stelle zählt nicht:
     * Sonst läse jemand der Leitstelle nach dem ersten GPS-Punkt die Nummer des Rettungspunkts von zu Hause vor.
     */
    fun targetsFor(here: GeoPoint): NearbyResult? =
        targets?.takeIf { TrackStats.distanceMeters(it.at, here) <= VALID_M && it.maps == mapVersions() }?.result

    /**
     * Neu lesen, wenn sich die Karten geändert haben oder [here] weit genug von der gelesenen Stelle liegt. Ein laufendes
     * Lesen endet erst: Auf dem Rad käme sonst nie ein Ergebnis. Der Bildschirm ruft das im Sekundentakt auf.
     */
    fun update(here: GeoPoint?) {
        if (!isOpen || here == null) return
        val versions = mapVersions()
        val files = versions.map { it.file }
        if (versions != readMaps) {
            forget()
            readMaps = versions
            placesJob = scope.launch {
                placesRead = PlacesRead(versions, read(IndexedPlaces(emptyList(), files, emptyList())) { readPlaces(files) })
            }
        }
        val moved = readAt?.let { TrackStats.distanceMeters(it, here) >= REREAD_M } ?: true
        if (moved && targetsJob?.isActive != true) {
            readAt = here
            targetsJob = scope.launch { targets = TargetsRead(here, versions, read(NOTHING_KNOWN) { readTargets(files, here) }) }
        }
    }

    /** Die Notfall-Seite darf an einer kaputten Karte nicht scheitern: dann gilt [otherwise], also „nicht bekannt“. */
    private suspend fun <T> read(otherwise: T, block: () -> T): T = try {
        runInterruptible(io, block)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Abgebrochenes Lesen endet oft als IOException: Es darf ein neueres nicht mit „nicht bekannt“ überschreiben.
        currentCoroutineContext().ensureActive()
        otherwise
    }

    private fun mapVersions() = maps().map { MapVersion(it, it.length(), it.lastModified()) }

    private fun forget() {
        targetsJob?.cancel()
        placesJob?.cancel()
        targetsJob = null
        targets = null
        placesRead = null
        readAt = null
        readMaps = null
    }

    fun saveState(out: Bundle) = out.putBoolean(KEY_OPEN, isOpen)

    fun restoreState(saved: Bundle?) {
        isOpen = saved?.getBoolean(KEY_OPEN) ?: false
    }

    companion object {
        /** Mindestens 2 km, sonst zählt eine gesunde Karte an ihren dünnen Stellen als unvollständig (Prüfer TF-NEARBY). */
        const val RADIUS_M = 5_000.0

        /**
         * So weit darf man von der gelesenen Stelle weg sein: 200 m sind auf dem Rad rund 30 s, das Lesen dauert mit dem
         * Sekundentakt meist unter 2 s. Weiter weg war es ein Sprung, dann gilt das Ergebnis nicht mehr.
         */
        const val VALID_M = 200.0

        /** Um [VALID_M] weiter gelesen, als die Seite nennt: So stimmt „im Umkreis von 5 km“ auch am Rand von [VALID_M]. */
        const val READ_RADIUS_M = RADIUS_M + VALID_M
        val KINDS = setOf(NearbyKind.RESCUE_POINT, NearbyKind.DEFIBRILLATOR)
        private const val REREAD_M = 50.0
        private const val KEY_OPEN = "emergency.open"
        private val NOTHING_KNOWN = NearbyResult(emptyList(), NearbyCoverage.NONE, emptyList())

        /**
         * Das nächste Ziel der Art [kind] bis [RADIUS_M] ab [here]; ist es nicht frei zugänglich, zusätzlich das nächste andere. Entfernung
         * und Richtung gelten ab [here], nicht ab der gelesenen Stelle.
         */
        fun nearest(result: NearbyResult, kind: NearbyKind, here: GeoPoint): List<NearbyPlace> {
            val sorted = result.places.filter { it.kind == kind }
                .map { it.copy(distanceM = TrackStats.distanceMeters(here, it.point), bearingDeg = PlaceSearch.bearing(here, it.point)) }
                .filter { it.distanceM <= RADIUS_M }
                .sortedBy { it.distanceM }
            val first = sorted.firstOrNull() ?: return emptyList()
            if (first.access != NearbyAccess.RESTRICTED) return listOf(first)
            return listOfNotNull(first, sorted.firstOrNull { it.access != NearbyAccess.RESTRICTED })
        }

        /**
         * Der nächste Ort bis [PLACE_LIMIT_M]. Ortsteile und Weiler kennt die Leitstelle oft nicht: Dann steht das nächste
         * Dorf oder die nächste Stadt mit dabei.
         */
        fun nearestPlaces(places: List<MapPlace>, here: GeoPoint): List<MapPlace> {
            val near = places.filter { TrackStats.distanceMeters(here, it.point) <= PLACE_LIMIT_M }
            fun List<MapPlace>.nearest() = minByOrNull { TrackStats.distanceMeters(here, it.point) }
            return listOfNotNull(near.nearest(), near.filter { it.kind in WELL_KNOWN }.nearest()).distinct()
        }

        private const val PLACE_LIMIT_M = 10_000.0
        private val WELL_KNOWN = setOf(PlaceKind.CITY, PlaceKind.TOWN, PlaceKind.VILLAGE)
    }
}

/** Eine neue Fassung derselben Karte kommt unter demselben Dateinamen: Größe und Zeit gehören darum dazu. */
data class MapVersion(val file: File, val length: Long, val modified: Long)

/** Ein Leseergebnis mit der Stelle und den Karten, für die es gilt. */
class TargetsRead(val at: GeoPoint, val maps: List<MapVersion>, val result: NearbyResult)

private class PlacesRead(val maps: List<MapVersion>, val index: IndexedPlaces)

/** Öffnet nur das Telefon mit der Nummer; wählen muss der Nutzer selbst. Braucht darum keine Berechtigung. */
// Context7: Android „Common intents“ (developer.android.com/guide/components/intents-common) — ACTION_DIAL mit tel:,
// ACTION_SENDTO mit smsto: und Extra „sms_body“ (nur SMS-Apps).
fun emergencyCallIntent(): Intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))

/** SMS-App mit fertigem Text; Empfänger wählen und senden muss der Nutzer dort. */
fun locationSmsIntent(context: Context, fix: LocationFix, style: CoordinateStyle): Intent =
    Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).putExtra("sms_body", locationText(context, fix, style))

/** Telefon mit 112 öffnen; liefert die Meldung, wenn das nicht geht. */
@StringRes
fun Context.openEmergencyCall(): Int? = try {
    startActivity(emergencyCallIntent())
    null
} catch (_: ActivityNotFoundException) {
    R.string.safe_no_phone_app
}

/** SMS-App öffnen, ohne SMS-App die normale Auswahl „Standort teilen mit …“. */
fun Context.openLocationSms(fix: LocationFix, style: CoordinateStyle) = try {
    startActivity(locationSmsIntent(this, fix, style))
} catch (_: ActivityNotFoundException) {
    startActivity(shareLocationIntent(this, fix, style))
}

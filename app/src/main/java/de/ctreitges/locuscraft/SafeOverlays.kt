package de.ctreitges.locuscraft

import android.location.LocationManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.lifecycleScope
import de.ctreitges.locuscraft.compass.CompassTarget
import de.ctreitges.locuscraft.compass.TargetKind
import de.ctreitges.locuscraft.location.OwnLocationFeed
import de.ctreitges.locuscraft.offline.NearbyReader
import de.ctreitges.locuscraft.offline.PlaceIndex
import de.ctreitges.locuscraft.points.ParkingRules
import de.ctreitges.locuscraft.points.ParkingSpot
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.EmergencyActions
import de.ctreitges.locuscraft.ui.EmergencyController
import de.ctreitges.locuscraft.ui.EmergencyLocation
import de.ctreitges.locuscraft.ui.EmergencyScreen
import de.ctreitges.locuscraft.ui.ParkingActions
import de.ctreitges.locuscraft.ui.ParkingController
import de.ctreitges.locuscraft.ui.ParkingHere
import de.ctreitges.locuscraft.ui.ParkingScreen
import de.ctreitges.locuscraft.ui.RoomParkingPoints
import de.ctreitges.locuscraft.ui.ScreenOverlay
import de.ctreitges.locuscraft.ui.currentMillis
import de.ctreitges.locuscraft.ui.openEmergencyCall
import de.ctreitges.locuscraft.ui.openLocationSms
import de.ctreitges.locuscraft.ui.routeToCar
import java.io.File

/** Parkplatz: Der Kompass liegt darüber, Zurück führt von ihm wieder hierher (Reihenfolge: `backTarget`). */
@Composable
internal fun MainActivity.ParkingOverlay(padding: PaddingValues, requestLocation: () -> Unit) {
    if (!parking.isOpen) return
    currentMillis() // zeichnet jede Sekunde neu und liest dabei die nächste Messung
    val fix = location.lastFix()
    Box(if (compass.isOpen) Modifier.clearAndSetSemantics {} else Modifier) {
        ScreenOverlay {
            ParkingScreen(
                parking = parking,
                here = ParkingHere(
                    fix,
                    ParkingRules.block(location.access, location.locationOn, location.fix, fix?.accuracyM),
                    location.denied,
                    hasMap = camera.shown != null,
                ),
                actions = ParkingActions(
                    onGo = { car, here ->
                        routeToCar(car, here, parking, coords, routeFromHere) { at ->
                            messages.say(null)
                            camera.showAll(listOf(here, at))
                        }
                    },
                    onCompass = { compass.open(CompassTarget(GeoPoint(it.lat, it.lon), it.name, TargetKind.POINT)) },
                    onAllowLocation = requestLocation,
                    onOpenAppSettings = location::openAppSettings,
                    onLocationSettings = location::openLocationSettings,
                ),
                modifier = Modifier.padding(padding),
            )
        }
    }
}

internal fun MainActivity.newParking() = ParkingController(resources, lifecycleScope, ParkingSpot(this), RoomParkingPoints(lib))

/** Sicherheit unterwegs: die Notfall-Seite, zuoberst über allen anderen Bildschirmen. */
@Composable
internal fun MainActivity.SafeOverlays(padding: PaddingValues, requestLocation: () -> Unit) {
    if (!emergency.isOpen) return
    BackHandler(onBack = emergency::close)
    // Ohne geladene Karte misst die Karte nicht; die Notfall-Seite dann selbst.
    val own = remember { OwnLocationFeed(getSystemService(LocationManager::class.java)) }
    DisposableEffect(appVisible, location.access) {
        if (appVisible) own.start()
        onDispose(own::stop)
    }
    ScreenOverlay {
        EmergencyScreen(
            emergency = emergency,
            fix = { LocationFix.better(location.lastFix(), own.fix) },
            location = EmergencyLocation(location.access, location.denied, location.locationOn),
            actions = EmergencyActions(
                onCall = { emergency.notice = openEmergencyCall() },
                onSms = { openLocationSms(it, settings.coordinates) },
                onAllowLocation = requestLocation,
                onOpenAppSettings = location::openAppSettings,
                onLocationSettings = location::openLocationSettings,
            ),
            modifier = Modifier.padding(padding),
        )
    }
}

internal fun MainActivity.newEmergency() = EmergencyController(
    scope = lifecycleScope,
    maps = { maps.oamParts.map { it.file } },
    readTargets = { files, here -> NearbyReader().read(files, here, EmergencyController.READ_RADIUS_M, EmergencyController.KINDS) },
    readPlaces = { files -> PlaceIndex(File(cacheDir, "places")).load(files) },
)

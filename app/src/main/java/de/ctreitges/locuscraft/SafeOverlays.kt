package de.ctreitges.locuscraft

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.lifecycleScope
import de.ctreitges.locuscraft.compass.CompassTarget
import de.ctreitges.locuscraft.compass.TargetKind
import de.ctreitges.locuscraft.points.ParkingRules
import de.ctreitges.locuscraft.points.ParkingSpot
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.FindFrame
import de.ctreitges.locuscraft.ui.HelpScreen
import de.ctreitges.locuscraft.ui.ParkingActions
import de.ctreitges.locuscraft.ui.ParkingController
import de.ctreitges.locuscraft.ui.ParkingHere
import de.ctreitges.locuscraft.ui.ParkingScreen
import de.ctreitges.locuscraft.ui.RoomParkingPoints
import de.ctreitges.locuscraft.ui.ScreenOverlay
import de.ctreitges.locuscraft.ui.closeLibraryMessage
import de.ctreitges.locuscraft.ui.currentMillis
import de.ctreitges.locuscraft.ui.routeToCar

/** Parkplatz: Der Kompass liegt darüber, Zurück führt von ihm wieder hierher (Reihenfolge: `backTarget`). */
@Composable
internal fun MainActivity.ParkingOverlay(padding: PaddingValues, requestLocation: () -> Unit) {
    if (!parking.isOpen) return
    currentMillis() // zeichnet jede Sekunde neu und liest dabei die nächste Messung
    val fix = location.lastFix()
    val saved = messages.recent(aboveTheMap = true)
    Box(if (compass.isOpen || help.isOpen) Modifier.clearAndSetSemantics {} else Modifier) {
        FindFrame(
            saved,
            Modifier.padding(padding),
            covered = compass.isOpen || help.isOpen || ride.isOpen,
            onDismiss = { closeLibraryMessage(library, messages, saved) },
            onAction = { messages.undo(saved, library::undo) },
        ) {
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
            )
        }
    }
}

/** Hilfe zuoberst: Ein „?“ gibt es auf jedem Bildschirm, auch auf der großen Anzeige. */
@Composable
internal fun MainActivity.HelpOverlay(padding: PaddingValues, navigating: Boolean) {
    if (!help.isOpen) return
    ScreenOverlay { HelpScreen(help, navigating = navigating, modifier = Modifier.padding(padding)) }
}

internal fun MainActivity.newParking() = ParkingController(
    resources, lifecycleScope, ParkingSpot(this), RoomParkingPoints(lib), onHidden = messages::say, onSaved = { library.selected.select(it) },
)

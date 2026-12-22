package de.ctreitges.locuscraft

import android.location.LocationManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import de.ctreitges.locuscraft.location.OwnLocationFeed
import de.ctreitges.locuscraft.offline.NearbyReader
import de.ctreitges.locuscraft.offline.PlaceIndex
import de.ctreitges.locuscraft.ui.EmergencyActions
import de.ctreitges.locuscraft.ui.EmergencyController
import de.ctreitges.locuscraft.ui.EmergencyLocation
import de.ctreitges.locuscraft.ui.EmergencyScreen
import de.ctreitges.locuscraft.ui.ScreenOverlay
import de.ctreitges.locuscraft.ui.openEmergencyCall
import de.ctreitges.locuscraft.ui.openLocationSms
import java.io.File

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
            fix = { location.mapLocation.lastFix() ?: own.fix },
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

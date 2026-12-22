package de.ctreitges.locuscraft

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationController

/** Fragt nach dem genauen Standort, wenn bisher nur der ungefähre erlaubt ist (große Anzeige, Kompass-Seite). */
@Composable
internal fun MainActivity.rememberPreciseRequest(): () -> Unit {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        location.refreshAccess()
        when {
            location.access == LocationAccess.PRECISE -> resumeRecordingService()
            // Android fragt nicht mehr nach: Nur die Einstellungen helfen noch.
            !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) -> location.openAppSettings()
        }
    }
    return { ask.launch(LocationController.LOCATION_PERMISSIONS) }
}

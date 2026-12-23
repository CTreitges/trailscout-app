package de.ctreitges.locuscraft.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.compass.Compass
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.navigation.GuidanceSession
import de.ctreitges.locuscraft.offline.PlaceSearch
import de.ctreitges.locuscraft.points.ParkingBlock
import de.ctreitges.locuscraft.points.ParkingRules
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.share.LocationShare
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.TsTopBar
import de.ctreitges.locuscraft.ui.theme.TsDimens

/**
 * Der Standort, wie die Parkplatz-Seite ihn braucht. [block] = warum er gerade nicht zählt; [denied] wie in `LocationController`.
 * Ohne Karte ([hasMap]) gibt es keinen Planer, also nur den Kompass.
 */
class ParkingHere(val fix: LocationFix?, val block: ParkingBlock?, val denied: Boolean = false, val hasMap: Boolean = true)

class ParkingActions(
    /** Route vom Standort zum Auto; der zweite Wert ist der Standort. */
    val onGo: (PointEntity, GeoPoint) -> Unit,
    val onCompass: (PointEntity) -> Unit,
    val onAllowLocation: () -> Unit,
    val onOpenAppSettings: () -> Unit,
    val onLocationSettings: () -> Unit,
)

/**
 * Parkplatz: Ist nichts gemerkt, gibt es nur „Hier parke ich“. Sonst führen „Zum Auto“ und der Kompass zurück. Was
 * gerade nicht geht, nennt den Grund und den Knopf, der hilft; der Kompass geht immer.
 */
@Composable
fun ParkingScreen(parking: ParkingController, here: ParkingHere, actions: ParkingActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        TsTopBar(stringResource(R.string.parking_title), parking::close, help = HelpPlace.PARKING)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = TsDimens.screenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            parking.notice?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            val car = parking.car
            when {
                !parking.ready -> Body(stringResource(R.string.parking_reading))
                car == null -> Park(parking, here, actions)
                else -> Return(car, parking, here, actions)
            }
        }
    }
}

@Composable
private fun Park(parking: ParkingController, here: ParkingHere, actions: ParkingActions) {
    Body(stringResource(R.string.parking_intro))
    val fix = here.fix.takeIf { here.block == null }
    if (fix != null) {
        Body(stringResource(R.string.parking_accuracy, LocationShare.accuracy(fix.accuracyM, stringResource(R.string.parking_accuracy_unknown))))
    } else {
        Blocked(here, R.string.parking_no_fix, actions)
    }
    TsPrimaryButton(
        stringResource(R.string.parking_set),
        { fix?.let { parking.park(it.point) } },
        Modifier.fillMaxWidth(),
        R.drawable.ic_ts_parking,
        enabled = fix != null && !parking.saving,
    )
}

@Composable
private fun Return(car: PointEntity, parking: ParkingController, here: ParkingHere, actions: ParkingActions) {
    val at = GeoPoint(car.lat, car.lon)
    // Fürs Merken zu ungenau, für den Weg zurück nicht: Wer im Wald steht, will trotzdem zum Auto.
    val inexact = here.block == ParkingBlock.TOO_INEXACT
    val fix = here.fix.takeIf { here.block == null || inexact }
    Text(car.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Body(stringResource(R.string.parking_since, LocationShare.time(car.createdAtMillis)))
    if (fix != null) {
        val away = TrackStats.distanceMeters(fix.point, at)
        Text(
            if (ParkingRules.atCar(away, fix.accuracyM)) stringResource(R.string.pointfix_at_car)
            else stringResource(R.string.parking_way, Compass.distance(away), GuidanceSession.compassWord(PlaceSearch.bearing(fix.point, at))),
            style = MaterialTheme.typography.titleLarge,
        )
        if (inexact) Reason(stringResource(R.string.fix3_start_inexact, LocationShare.accuracy(fix.accuracyM, stringResource(R.string.parking_accuracy_unknown))))
    } else {
        Blocked(here, R.string.parking_go_no_fix, actions)
    }
    if (!here.hasMap) Reason(R.string.parking_go_no_map)
    TsPrimaryButton(
        stringResource(R.string.parking_go),
        { fix?.let { actions.onGo(car, it.point) } },
        Modifier.fillMaxWidth(),
        R.drawable.ic_ts_route,
        enabled = fix != null && here.hasMap,
    )
    TsSecondaryButton(stringResource(R.string.parking_compass), { actions.onCompass(car) }, Modifier.fillMaxWidth(), R.drawable.ic_ts_gps)
    TsSecondaryButton(stringResource(R.string.parking_collected), parking::collected, Modifier.fillMaxWidth())
    Body(stringResource(R.string.parking_collected_hint))
}

/** Grund und Abhilfe; [noFix] sagt, was ohne frischen Standort zu tun ist. */
@Composable
private fun Blocked(here: ParkingHere, @StringRes noFix: Int, actions: ParkingActions) = when (here.block) {
    ParkingBlock.NOT_ALLOWED -> LocationPermissionBox(here.denied, actions.onAllowLocation, actions.onOpenAppSettings)
    ParkingBlock.LOCATION_OFF -> LocationOffBox(actions.onLocationSettings)
    ParkingBlock.APPROXIMATE -> {
        Reason(R.string.parking_needs_precise)
        TsSecondaryButton(stringResource(R.string.location_open_settings), actions.onOpenAppSettings, Modifier.fillMaxWidth())
    }
    ParkingBlock.TOO_INEXACT -> Reason(
        stringResource(R.string.parking_too_inexact, LocationShare.accuracy(here.fix?.accuracyM, stringResource(R.string.parking_accuracy_unknown))),
    )
    ParkingBlock.NO_FIX, null -> Reason(noFix)
}

@Composable
private fun Reason(@StringRes text: Int) = Reason(stringResource(text))

@Composable
private fun Reason(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun Body(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge)

package de.ctreitges.locuscraft.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.compass.Compass
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.navigation.GuidanceSession
import de.ctreitges.locuscraft.offline.IndexedPlaces
import de.ctreitges.locuscraft.offline.MapPlace
import de.ctreitges.locuscraft.offline.NearbyAccess
import de.ctreitges.locuscraft.offline.NearbyCoverage
import de.ctreitges.locuscraft.offline.NearbyKind
import de.ctreitges.locuscraft.offline.NearbyPlace
import de.ctreitges.locuscraft.offline.NearbyResult
import de.ctreitges.locuscraft.offline.PlaceSearch
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.share.LocationShare
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.TsTopBar
import de.ctreitges.locuscraft.ui.theme.TsDimens

/** Was die App vom Standort sehen darf; [denied] und [locationOn] wie in `LocationController`. */
class EmergencyLocation(val access: LocationAccess, val denied: Boolean = false, val locationOn: Boolean = true)

class EmergencyActions(
    val onCall: () -> Unit,
    val onSms: (LocationFix) -> Unit,
    val onAllowLocation: () -> Unit,
    val onOpenAppSettings: () -> Unit,
    val onLocationSettings: () -> Unit,
)

/**
 * Notfall-Seite: „112 anrufen“ bleibt oben stehen, darunter steht, was man am Telefon sagen muss. Was die Karte nicht
 * weiß, steht auch so da: Aus fehlenden Daten wird nie „es gibt keinen“.
 */
@Composable
fun EmergencyScreen(
    emergency: EmergencyController,
    fix: () -> LocationFix?,
    location: EmergencyLocation,
    actions: EmergencyActions,
    modifier: Modifier = Modifier,
    nowMillis: Long = currentMillis(), // der Takt liest auch die nächste Messung
) {
    val shown = fix()
    LaunchedEffect(nowMillis, shown?.point) { emergency.update(shown?.point) }
    Column(modifier.fillMaxSize()) {
        TsTopBar(stringResource(R.string.safe_title), emergency::close)
        Column(
            Modifier.padding(horizontal = TsDimens.screenPadding).padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CallButton(actions.onCall)
            emergency.notice?.let { Warning(it) }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = TsDimens.screenPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Body(R.string.safe_call_hint)
            Text(stringResource(R.string.safe_say_place_first), style = MaterialTheme.typography.titleLarge)
            Position(shown, nowMillis, location, actions)
            if (shown != null) {
                // Aus einer alten oder ungenauen Position wäre der „nächste“ Rettungspunkt geraten.
                val exact = location.access == LocationAccess.PRECISE && (shown.accuracyM ?: Float.MAX_VALUE) <= EXACT_M
                if (!isOld(shown, nowMillis)) {
                    NearestPlace(emergency.places, shown.point, exact)
                    if (exact) {
                        val targets = emergency.targetsFor(shown.point)
                        Targets(R.string.safe_rescue_title, NearbyKind.RESCUE_POINT, targets, shown.point)
                        Targets(R.string.safe_defibrillator_title, NearbyKind.DEFIBRILLATOR, targets, shown.point)
                    } else {
                        Body(R.string.safe_too_inexact)
                    }
                }
                TsSecondaryButton(stringResource(R.string.safe_sms), { actions.onSms(shown) }, Modifier.fillMaxWidth(), R.drawable.ic_ts_sharepos)
                Body(R.string.safe_sms_hint)
            }
            SectionHeading(R.string.safe_during_call_title)
            Body(R.string.safe_during_call)
            Body(R.string.help_sos_5)
        }
    }
}

/** Ungenauer als so viele Meter: kein Rettungspunkt, keine Entfernung zum Ort, Warnung im geteilten Text. */
internal const val EXACT_M = 200f

@Composable
private fun CallButton(onCall: () -> Unit) {
    Button(
        onClick = onCall,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
    ) {
        Text(stringResource(R.string.safe_call), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    }
}

/** Koordinaten zum Vorlesen oder der Grund, warum keine da sind, mit dem Knopf, der hilft. */
@Composable
private fun Position(fix: LocationFix?, nowMillis: Long, location: EmergencyLocation, actions: EmergencyActions) {
    val allowed = location.access != LocationAccess.NONE
    if (allowed && !location.locationOn) LocationOffBox(actions.onLocationSettings)
    if (location.access == LocationAccess.APPROXIMATE) {
        Warning(R.string.safe_approximate)
        TsPrimaryButton(stringResource(R.string.location_open_settings), actions.onOpenAppSettings, Modifier.fillMaxWidth())
    }
    if (fix != null) {
        val old = isOld(fix, nowMillis)
        // Über den Zahlen: Wer sie vorliest, muss das vorher wissen (nach dem Start steht hier die letzte bekannte Position).
        if (old) Warning(stringResource(R.string.safe_old, LocationShare.time(fix.timeMillis)))
        LocationValues(fix, nowMillis, warnOld = false)
        if (!old) return
    }
    if (!allowed) {
        LocationPermissionBox(location.denied, actions.onAllowLocation, actions.onOpenAppSettings)
    } else if (location.locationOn) {
        LocationSearching()
    }
    Body(R.string.help_sos_t1)
}

@Composable
private fun NearestPlace(index: IndexedPlaces?, here: GeoPoint, exact: Boolean) {
    val near = remember(index, here) { index?.let { EmergencyController.nearestPlaces(it.places, here) } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionHeading(R.string.safe_place_title)
        if (index == null || near == null) {
            Body(R.string.safe_reading)
            return@Column
        }
        near.forEach { Strong(if (exact) whereFrom(it, here) else stringResource(R.string.safe_place_about, it.name)) }
        val damaged = index.unreadable.isNotEmpty() || index.withoutPlaces.isNotEmpty()
        when {
            index.places.isEmpty() -> Body(R.string.safe_place_no_data)
            damaged -> Body(R.string.safe_place_partial)
            near.isEmpty() -> Body(R.string.safe_place_unknown)
        }
    }
}

/**
 * „Du bist 2,9 km südöstlich der Ortsmitte von Adenau“: vom Ort aus gesehen, denn so sucht die Leitstelle. „Adenau, Richtung Nordwest“
 * verstünde sie umgekehrt. Die Karte kennt nur die Ortsmitte; in einer Stadt kann man 5 km davon weg und noch darin sein.
 */
@Composable
private fun whereFrom(place: MapPlace, here: GeoPoint): String {
    val sides = stringArrayResource(R.array.safe_sides)
    val side = sides[((PlaceSearch.bearing(place.point, here) + 22.5) / 45).toInt().mod(sides.size)]
    return stringResource(R.string.safe_place_from, Compass.distance(TrackStats.distanceMeters(here, place.point)), side, place.name)
}

@Composable
private fun Targets(@StringRes title: Int, kind: NearbyKind, result: NearbyResult?, here: GeoPoint) {
    val found = remember(result, here) { result?.let { EmergencyController.nearest(it, kind, here) } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionHeading(title)
        if (result == null || found == null) {
            Body(R.string.safe_reading)
            return@Column
        }
        found.forEach { Target(it) }
        when (result.coverage) {
            NearbyCoverage.COMPLETE -> if (found.isEmpty()) Body(R.string.safe_none_in_map)
            NearbyCoverage.PARTIAL -> Body(if (found.isEmpty()) R.string.safe_partial_empty else R.string.safe_partial)
            NearbyCoverage.NONE -> Body(R.string.safe_no_data)
        }
    }
}

@Composable
private fun Target(place: NearbyPlace) {
    Column {
        if (place.kind == NearbyKind.RESCUE_POINT) {
            Strong(place.name?.let { stringResource(R.string.safe_rescue_number, it) } ?: stringResource(R.string.safe_rescue_no_number))
        } else {
            place.name?.let { Strong(it) }
        }
        Way(place.distanceM, place.bearingDeg)
        when (place.access) {
            NearbyAccess.RESTRICTED -> Body(R.string.safe_access_restricted)
            // Am Rettungspunkt trifft man sich draußen; beim Gerät zählt, ob man herankommt.
            NearbyAccess.UNKNOWN -> if (place.kind == NearbyKind.DEFIBRILLATOR) Body(R.string.safe_access_unknown)
            NearbyAccess.FREE -> Unit
        }
    }
}

/** „350 m von dir aus Richtung Nordost“. */
@Composable
private fun Way(distanceM: Double, bearingDeg: Double) {
    Text(
        stringResource(R.string.safe_way, Compass.distance(distanceM), GuidanceSession.compassWord(bearingDeg)),
        style = MaterialTheme.typography.titleLarge,
    )
}

@Composable
private fun SectionHeading(@StringRes text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun Strong(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
}

@Composable
private fun Body(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Warning(@StringRes text: Int) = Warning(stringResource(text))

@Composable
private fun Warning(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

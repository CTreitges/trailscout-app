package de.ctreitges.locuscraft

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.recording.ProblemAction
import de.ctreitges.locuscraft.ui.KeepScreenOn
import de.ctreitges.locuscraft.ui.LiveRideScreen
import de.ctreitges.locuscraft.ui.RecordingUi
import de.ctreitges.locuscraft.ui.RideActions
import de.ctreitges.locuscraft.ui.ScreenOverlay
import de.ctreitges.locuscraft.ui.components.ScreenBackHandler
import de.ctreitges.locuscraft.ui.keepsScreenOn

/** Große Anzeige über allem anderen; dazu der Schalter „Bildschirm an während der Aufzeichnung“, der auch auf der Karte gilt. */
@Composable
internal fun MainActivity.RideOverlay(
    padding: PaddingValues,
    recording: RecordingUi,
    points: List<TrackPointEntity>,
    navigation: NavState?,
    onAllowLocation: () -> Unit,
    onRecordingProblem: (ProblemAction) -> Unit,
) {
    if (keepsScreenOn(recording, settings.keepScreenOnRecording)) KeepScreenOn()
    ScreenBackHandler(enabled = ride.isOpen) { ride.close() }
    if (!ride.isOpen) return
    val askPrecise = rememberPreciseRequest()
    Box(if (help.isOpen) Modifier.clearAndSetSemantics {} else Modifier) {
        ScreenOverlay {
            LiveRideScreen(
                location = location::lastLocation,
                visible = appVisible,
                access = location.access,
                locationOn = location.locationOn,
                recording = recording,
                points = points,
                navigation = navigation,
                actions = RideActions(
                    onBack = ride::close,
                    onAllowLocation = onAllowLocation,
                    onOpenAppSettings = location::openAppSettings,
                    onAllowPrecise = askPrecise,
                    onLocationSettings = location::openLocationSettings,
                    onRecordingProblem = onRecordingProblem,
                ),
                modifier = Modifier.padding(padding),
                denied = location.denied,
            )
        }
    }
}

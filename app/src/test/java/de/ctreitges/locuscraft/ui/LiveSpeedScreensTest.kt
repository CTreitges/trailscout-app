package de.ctreitges.locuscraft.ui

import android.location.Location
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * Große Anzeige und Kompass-Seite mit echten Quellen nebeneinander: gleiche Positionen, gleiches Tempo, und nach 30 s
 * ohne Messung auf beiden „unbekannt“ mit Hinweis. Die Kompass-Seite bekommt die lange Frist von „ungefähr“ (15 min).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM], qualifiers = "w411dp-h914dp")
class LiveSpeedScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private var location: Location? = null
    private var meters = 0.0

    private var askedPrecise = 0

    private fun showBoth(access: LocationAccess = LocationAccess.PRECISE) = rule.setContent {
        val approximate = access == LocationAccess.APPROXIMATE
        val actions = RideActions(onBack = {}, onAllowPrecise = { askedPrecise++ })
        Column {
            Box(Modifier.weight(1f)) {
                LiveRideScreen({ location }, true, access, true, RecordingUi.Idle, emptyList(), null, actions)
            }
            Box(Modifier.weight(1f)) {
                LiveCompassScreen(
                    { location }, true, true, LocationState.staleAfterMs(LocationAccess.APPROXIMATE), null, {}, {},
                    approximate = approximate, onAllowPrecise = { askedPrecise++ },
                )
            }
        }
    }

    /** Neue Position [step] Meter weiter; [speedMps] nur mit GPS. */
    private fun move(step: Double, accuracyM: Float, speedMps: Float? = null) {
        meters += step
        location = Location("gps").apply {
            latitude = 50.2 + meters / 111_195.0
            longitude = 6.8
            accuracy = accuracyM
            speedMps?.let { speed = it }
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
    }

    private fun pass(seconds: Int) = repeat(seconds) {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        rule.mainClock.advanceTimeBy(1_000)
    }

    private fun bothShow(speed: String) {
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription("Tempo $speed").assertCountEquals(2)
        rule.onAllNodesWithText(HINT).assertCountEquals(if (speed == "unbekannt") 2 else 0)
    }

    @Test
    fun oldSpeedDisappearsOnBothScreensAlthoughPositionsKeepComing() {
        showBoth()
        move(0.0, 5f, 7f)
        pass(1)
        bothShow("25 km/h")
        // GPS weg, Halt mit streuenden Netzwerk-Positionen: Auch ein Sprung über 140 m in 20 s ist kein Tempo.
        pass(19)
        for (jump in listOf(140.0, 30.0, -200.0, 0.0)) {
            move(jump, 50f)
            pass(5)
            bothShow("unbekannt")
        }
        move(5.0, 5f, 5f)
        pass(2)
        bothShow("18 km/h")
        // Gar keine Position mehr: Die Kompass-Seite wartete sonst 15 min. Die genaue Grenze prüft LiveSpeedTest.
        pass(26)
        bothShow("18 km/h")
        pass(6)
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription("Tempo unbekannt").assertCountEquals(2)
    }

    @Test
    fun computedSpeedAndStandstillAreTheSameOnBothScreens() {
        showBoth()
        move(0.0, 5f)
        pass(20)
        move(140.0, 5f)
        pass(2)
        bothShow("25 km/h")
        pass(8)
        move(10.0, 5f)
        pass(18)
        bothShow("25 km/h")
        pass(5)
        bothShow("unbekannt")
        move(0.0, 5f, 0.2f)
        pass(2)
        bothShow("0 km/h")
    }

    /** Nur „ungefähr“ erlaubt: Es kommt nie ein genaues GPS-Signal, also nennen beide Seiten die Erlaubnis. */
    @Test
    fun approximateAccessShowsTheSameHintWithButtonOnBothScreens() {
        showBoth(LocationAccess.APPROXIMATE)
        for (step in listOf(0.0, 900.0)) {
            bothNamePermission()
            move(step, 2_000f)
            pass(20)
        }
        bothNamePermission()
        rule.onAllNodesWithContentDescription("Tempo unbekannt").assertCountEquals(2)
        for (i in 0..1) rule.onAllNodesWithText("Genauen Standort erlauben")[i].performScrollTo().performClick()
        assertEquals(2, askedPrecise)
    }

    private fun bothNamePermission() {
        rule.waitForIdle()
        rule.onAllNodesWithText("Nur der ungefähre Standort ist erlaubt. Tempo, Höhe und Navigation brauchen den genauen.").assertCountEquals(2)
        rule.onAllNodesWithText("Genauen Standort erlauben").assertCountEquals(2)
        rule.onAllNodesWithText(HINT).assertCountEquals(0)
        rule.onAllNodesWithText("Suche GPS-Signal", substring = true).assertCountEquals(0)
    }

    private companion object {
        const val HINT = "Kein aktuelles Tempo. Es erscheint mit dem nächsten genauen GPS-Signal."
    }
}

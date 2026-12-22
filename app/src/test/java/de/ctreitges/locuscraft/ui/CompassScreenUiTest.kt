package de.ctreitges.locuscraft.ui

import android.location.Location
import android.os.Bundle
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performScrollTo
import de.ctreitges.locuscraft.points.PointForm
import de.ctreitges.locuscraft.points.PointSymbol
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.compass.CompassTarget
import de.ctreitges.locuscraft.compass.Heading
import de.ctreitges.locuscraft.compass.HeadingOrigin
import de.ctreitges.locuscraft.compass.TargetKind
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * GPS-/Kompass-Bildschirm (M3b K2/K3): Werte, Ziel mit Luftlinie, Hinweise ohne Sensor, ohne GPS und ohne Erlaubnis.
 * Bildschirmgröße wie das Pixel 9 (411 × 914 dp).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompassScreenUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val daun = CompassFix(GeoPoint(50.1986, 6.8319), accuracyM = 8f, speedMps = 15 / 3.6, altitudeM = null)
    private val adenau = CompassTarget(GeoPoint(50.3837, 6.9337), "Adenau", TargetKind.MARKED)
    private var allowed = 0
    private var closed = 0
    private var switchedOn = 0
    private var appSettings = 0
    private var askedPrecise = 0

    private fun ui(
        fix: CompassFix? = daun,
        target: CompassTarget? = adenau,
        heading: Heading = Heading(null, HeadingOrigin.NONE),
        hasSensor: Boolean = false,
        unreliable: Boolean = false,
        hasPermission: Boolean = true,
        stale: Boolean = false,
        locationOn: Boolean = true,
        denied: Boolean = false,
        approximate: Boolean = false,
    ) = CompassUi(hasPermission, fix, stale, heading, hasSensor, unreliable, target, locationOn, denied, approximate)

    private fun show(state: CompassUi) {
        rule.setContent {
            CompassScreen(
                state, onAllowLocation = { allowed++ }, onClose = { closed++ }, onLocationSettings = { switchedOn++ },
                onOpenAppSettings = { appSettings++ }, onAllowPrecise = { askedPrecise++ },
            )
        }
    }

    private fun stateIs(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    @Test
    fun targetShowsLineDirectionAndArrow() {
        show(ui())
        rule.onNodeWithText("Ziel: Adenau").assertIsDisplayed()
        rule.onNodeWithTag(TARGET_LINE_TAG).assertIsDisplayed()
        rule.onNodeWithText("21,8 km Luftlinie · Richtung 19° Nord").assertIsDisplayed()
        rule.onNodeWithTag(ROSE_TAG).assert(
            stateIs("Richtung des Handys unbekannt, Norden oben. Ziel liegt 19° Nord, 21,8 km entfernt"),
        )
    }

    @Test
    fun valuesAreShownBigAndUnknownAsDash() {
        show(ui())
        rule.onNodeWithText("N 50,19860°   O 6,83190°").assertIsDisplayed()
        rule.onNodeWithContentDescription("Genauigkeit ± 8 m").assertIsDisplayed()
        rule.onNodeWithContentDescription("Tempo 15 km/h").assertIsDisplayed()
        rule.onNodeWithContentDescription("Höhe unbekannt").assertIsDisplayed()
    }

    @Test
    fun withoutSensorAndStandingExplainsNorthUp() {
        show(ui())
        rule.onNodeWithText("Blickrichtung unbekannt").assertIsDisplayed()
        rule.onNodeWithText("Kein Kompass-Sensor: Die Richtung erscheint, sobald du dich bewegst. Bis dahin ist Norden oben.")
            .assertIsDisplayed()
    }

    @Test
    fun withoutSensorMovingUsesGpsCourse() {
        show(ui(heading = Heading(180.0, HeadingOrigin.COURSE)))
        rule.onNodeWithText("Blickrichtung 180° Süd").assertIsDisplayed()
        rule.onNodeWithText("Kein Kompass-Sensor: Richtung aus der GPS-Bewegung.").assertIsDisplayed()
        rule.onNodeWithTag(ROSE_TAG).assert(stateIs("Handy zeigt nach 180° Süd. Ziel liegt 19° Nord, 21,8 km entfernt"))
    }

    @Test
    fun sensorShowsHeadingAndCalibrationHint() {
        show(ui(heading = Heading(90.0, HeadingOrigin.SENSOR), hasSensor = true, unreliable = true))
        rule.onNodeWithText("Blickrichtung 90° Ost").assertIsDisplayed()
        rule.onNodeWithText("Richtung vom Kompass-Sensor.").assertIsDisplayed()
        rule.onNodeWithText("Kompass ungenau: Handy ein paarmal in Form einer 8 schwenken.").assertIsDisplayed()
    }

    @Test
    fun sensorNotYetDeliveringSaysStartingNotMissing() {
        // Review PR #29: mit Sensor, der noch nichts geliefert hat, stand „Kein Kompass-Sensor …“.
        show(ui(heading = Heading(200.0, HeadingOrigin.COURSE), hasSensor = true))
        rule.onNodeWithText("Kompass-Sensor startet …").assertIsDisplayed()
        rule.onNodeWithText("Kein Kompass-Sensor", substring = true).assertDoesNotExist()
    }

    @Test
    fun staleFixHidesOldSpeed() {
        // Review PR #29: nach GPS-Verlust stand das letzte Tempo weiter da.
        show(ui(stale = true))
        rule.onNodeWithContentDescription("Tempo unbekannt").assertIsDisplayed()
        rule.onNodeWithText("Suche GPS-Signal …").assertIsDisplayed()
        // Zweites Review: auch am Ziel steht, dass die Luftlinie ab der alten Position gilt.
        rule.onNodeWithText("Ab deinem letzten bekannten Standort – das GPS-Signal fehlt gerade.").assertIsDisplayed()
    }

    @Test
    fun freshFixHasNoStaleNoteAtTarget() {
        show(ui())
        rule.onNodeWithText("Ab deinem letzten bekannten Standort", substring = true).assertDoesNotExist()
    }

    @Test
    fun spokenHeadingIsRoundedForScreenReaders() {
        show(ui(heading = Heading(93.0, HeadingOrigin.SENSOR), hasSensor = true))
        rule.onNodeWithText("Blickrichtung 93° Ost").assertIsDisplayed()
        rule.onNodeWithTag(ROSE_TAG).assert(stateIs("Handy zeigt nach 90° Ost. Ziel liegt 19° Nord, 21,8 km entfernt"))
    }

    @Test
    fun compassButtonInPointFormDropsKeyboardFocus() {
        // Review PR #29: Tastatur blieb über dem Kompass offen und tippte ins verdeckte Formular.
        var opened: String? = null
        rule.setContent {
            PointEditScreen(
                initial = PointForm("Hütte", PointSymbol.entries.first(), "", ""),
                isNew = false,
                coordinates = "N 50,38370°   O 6,93370°",
                folders = emptyList(),
                onSave = {},
                onCancel = {},
                onDelete = null,
                onCompass = { opened = it },
            )
        }
        rule.onNodeWithText("Hütte").performClick()
        rule.onAllNodes(isFocused()).assertCountEquals(1)
        rule.onNodeWithText("Richtung im Kompass").performScrollTo().performClick()
        assertEquals("Hütte", opened)
        rule.onAllNodes(isFocused()).assertCountEquals(0)
    }

    @Test
    fun controllerKeepsChosenPointOverRestore() {
        val c = CompassController()
        c.open(adenau.copy(kind = TargetKind.POINT))
        val saved = Bundle().also(c::saveState)
        val back = CompassController().apply { restoreState(saved) }
        assertTrue(back.isOpen)
        assertEquals(adenau.copy(kind = TargetKind.POINT), back.point)
        back.close()
        assertEquals(null, back.point)
    }

    @Test
    fun withoutTargetExplainsWhereOneComesFrom() {
        show(ui(target = null))
        rule.onNodeWithText("Kein Ziel gesetzt", substring = true).assertIsDisplayed()
    }

    @Test
    fun targetWithoutNameUsesItsKind() {
        show(ui(target = CompassTarget(GeoPoint(50.3, 6.9), null, TargetKind.NAVIGATION)))
        rule.onNodeWithText("Ziel: Ende der Navigation").assertIsDisplayed()
    }

    @Test
    fun withoutFixWaitsForGps() {
        show(ui(fix = null))
        rule.onNodeWithText("Pfeil und Entfernung erscheinen mit dem ersten GPS-Signal.").assertIsDisplayed()
        rule.onNodeWithText("Suche GPS-Signal", substring = true).assertIsDisplayed()
    }

    @Test
    fun liveScreenReadsPositionOnlyWhileVisible() {
        var visible by mutableStateOf(false)
        var reads = 0
        val loc = Location("gps").apply {
            latitude = 50.1986
            longitude = 6.8319
            accuracy = 5f
            altitude = 459.0
            mslAltitudeMeters = 412.0
            elapsedRealtimeNanos = 1_000_000L
        }
        rule.setContent {
            LiveCompassScreen(
                location = { reads++; loc },
                visible = visible,
                hasPermission = true,
                staleAfterMs = Long.MAX_VALUE,
                target = adenau,
                onAllowLocation = {},
                onClose = {},
            )
        }
        rule.mainClock.advanceTimeBy(2_000)
        assertEquals("unsichtbar: keine Messung", 0, reads)
        visible = true
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        assertTrue(reads > 0)
        rule.onNodeWithText("N 50,19860°   O 6,83190°").assertIsDisplayed()
        rule.onNodeWithContentDescription("Höhe 412 m").assertIsDisplayed()
        rule.onNodeWithText("21,8 km Luftlinie · Richtung 19° Nord").assertIsDisplayed()
        // Robolectric hat keinen Rotationsvektor: Hinweis auf den GPS-Weg.
        rule.onNodeWithText("Blickrichtung unbekannt").assertIsDisplayed()
    }

    @Test
    fun approximateLocationOffersThePreciseOne() {
        show(ui(fix = daun.copy(speedMps = null), approximate = true))
        rule.onNodeWithText("Nur der ungefähre Standort ist erlaubt.", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Kein aktuelles Tempo.", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Genauen Standort erlauben").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, askedPrecise)
    }

    /** Ohne genaue Erlaubnis kommt nie GPS: Bei alter Position steht nur der Hinweis auf die Erlaubnis (Prüfer TF-SPEED). */
    @Test
    fun oldApproximatePositionDoesNotPromiseGps() {
        show(ui(stale = true, approximate = true))
        rule.onNodeWithText("Nur der ungefähre Standort ist erlaubt.", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Suche GPS-Signal", substring = true).assertDoesNotExist()
    }

    /** Reihenfolge wie auf der großen Anzeige: erst der ausgeschaltete Standort, dann die genaue Erlaubnis. */
    @Test
    fun switchedOffGoesBeforeApproximate() {
        show(ui(locationOn = false, approximate = true))
        rule.onNodeWithText("Standort einschalten").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Genauen Standort erlauben").assertDoesNotExist()
    }

    @Test
    fun locationSwitchedOffIsNamedInsteadOfSearching() {
        show(ui(fix = null, locationOn = false))
        rule.onNodeWithText("Der Standort ist am Handy ausgeschaltet.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Suche GPS-Signal", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Standort einschalten").performScrollTo().performClick()
        assertEquals(1, switchedOn)
    }

    @Test
    fun locationSwitchedOffWithAnOldPositionDoesNotSearchEither() {
        show(ui(stale = true, locationOn = false))
        rule.onNodeWithText("Der Standort ist am Handy ausgeschaltet.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Suche GPS-Signal …").assertDoesNotExist()
        rule.onNodeWithText("N 50,19860°   O 6,83190°").performScrollTo().assertIsDisplayed()
    }

    /** Audit S4: Nach einer Ablehnung zeigt Android keinen Dialog mehr. */
    @Test
    fun afterDenialTheCompassLeadsToTheSettings() {
        show(ui(fix = null, hasPermission = false, denied = true))
        rule.onNodeWithText("Standort erlauben").assertDoesNotExist()
        rule.onNodeWithText("Einstellungen öffnen").performScrollTo().performClick()
        assertEquals(1, appSettings)
        assertEquals(0, allowed)
    }

    @Test
    fun withoutPermissionOffersToAllowAndCloses() {
        show(ui(fix = null, hasPermission = false))
        rule.onNodeWithText("Standort erlauben").performClick()
        assertEquals(1, allowed)
        rule.onNodeWithText("Schließen").performClick()
        assertEquals(1, closed)
    }
}

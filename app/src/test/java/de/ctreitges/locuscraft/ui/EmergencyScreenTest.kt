package de.ctreitges.locuscraft.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.coordinates.CoordinateStyle
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.offline.IndexedPlaces
import de.ctreitges.locuscraft.offline.MapPlace
import de.ctreitges.locuscraft.offline.NearbyAccess
import de.ctreitges.locuscraft.offline.NearbyCoverage
import de.ctreitges.locuscraft.offline.NearbyKind
import de.ctreitges.locuscraft.offline.NearbyPlace
import de.ctreitges.locuscraft.offline.NearbyResult
import de.ctreitges.locuscraft.offline.PlaceKind
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.share.LocationShare
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.show
import java.io.File
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Notfall-Seite: Was sie sagt, muss stimmen. 112 steht immer da, fehlende Daten heißen nie „es gibt keinen“. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmergencyScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val here = GeoPoint(50.36, 6.95)
    private var fix: LocationFix? = LocationFix(here, 7.6f, 1_764_610_330_000L)
    private val called = mutableListOf<String>()
    private var maps by mutableStateOf(listOf(File("eifel.map")))
    private var result = NearbyResult(emptyList(), NearbyCoverage.COMPLETE, emptyList())
    private val readAt = mutableListOf<GeoPoint>()
    private var placeReads = 0
    private var broken = false
    private var places = IndexedPlaces(
        listOf(MapPlace("Adenau", PlaceKind.TOWN, GeoPoint(50.3837, 6.9337)), MapPlace("Daun", PlaceKind.TOWN, GeoPoint(50.1986, 6.8319))),
        unreadable = emptyList(), withoutPlaces = emptyList(),
    )
    private val emergency = EmergencyController(
        scope = CoroutineScope(Dispatchers.Unconfined),
        maps = { maps },
        readTargets = { _, at -> readAt += at; check(!broken); result },
        readPlaces = {
            placeReads++
            check(!broken)
            places
        },
        io = Dispatchers.Unconfined,
    )
    private val actions = EmergencyActions(
        onCall = { called += "112" },
        onSms = { called += "SMS ${it.point.lat}" },
        onAllowLocation = { called += "erlauben" },
        onOpenAppSettings = { called += "App-Einstellungen" },
        onLocationSettings = { called += "einschalten" },
    )

    /** Ziel [north] Grad nördlich des Standorts; 0,01° sind 1,1 km. */
    private fun target(kind: NearbyKind, north: Double, name: String? = null, access: NearbyAccess = NearbyAccess.UNKNOWN) =
        NearbyPlace(name, kind, kind.name, GeoPoint(here.lat + north, here.lon), distanceM = 1.0, bearingDeg = 90.0, access)

    private fun found(vararg places: NearbyPlace, coverage: NearbyCoverage = NearbyCoverage.COMPLETE) {
        result = NearbyResult(places.toList(), coverage, emptyList())
    }

    private fun show(location: EmergencyLocation = EmergencyLocation(LocationAccess.PRECISE), fontScale: Float = 1f) {
        emergency.open()
        // Feste Uhrzeit: Mit dem Sekundentakt käme der Bildschirm nie zur Ruhe, und Rollen wartet darauf.
        rule.show(fontScale) { EmergencyScreen(emergency, { fix }, location, actions, nowMillis = 1_764_610_340_000L) }
    }

    private fun sees(text: String) = rule.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()

    private fun callIsOnTop() = rule.onNodeWithText("112 anrufen").assertIsDisplayed().assertHeightIsAtLeast(72.dp)

    @Test
    fun callOnlyOpensTheDialer() {
        show()
        callIsOnTop().performClick()
        assertEquals(listOf("112"), called)
        val intent = emergencyCallIntent()
        assertEquals("nie selbst anrufen", Intent.ACTION_DIAL, intent.action)
        assertEquals("tel:112", intent.dataString)
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.exists() }
        assertFalse("Recht zum Anrufen", "CALL_PHONE" in manifest.readText())
    }

    @Test
    fun withoutPermissionNamesTheReason() {
        fix = null
        show(EmergencyLocation(LocationAccess.NONE))
        callIsOnTop()
        sees("Ohne Standort-Erlaubnis kennt die App deinen Standort nicht.")
        sees("Nenne, was du siehst")
        rule.onNodeWithText("Standort erlauben").performScrollTo().performClick()
        assertEquals(listOf("erlauben"), called)
        rule.onNodeWithText("Standort per SMS teilen").assertDoesNotExist()
        assertTrue("ohne Standort gelesen", readAt.isEmpty())
    }

    @Test
    fun afterDenialLeadsToTheSettings() {
        fix = null
        show(EmergencyLocation(LocationAccess.NONE, denied = true))
        rule.onNodeWithText("Standort erlauben").assertDoesNotExist()
        rule.onNodeWithText("Einstellungen öffnen").performScrollTo().performClick()
        assertEquals(listOf("App-Einstellungen"), called)
    }

    @Test
    fun switchedOffLocationIsNamed() {
        fix = null
        show(EmergencyLocation(LocationAccess.PRECISE, locationOn = false))
        sees("Der Standort ist am Handy ausgeschaltet.")
        rule.onNodeWithText("Suche GPS-Signal", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Standort einschalten").performScrollTo().performClick()
        assertEquals(listOf("einschalten"), called)
    }

    @Test
    fun searchingTurnsIntoCoordinatesByItself() {
        val first = fix
        fix = null
        emergency.open()
        rule.mainClock.autoAdvance = false // hier läuft der echte Sekundentakt
        rule.show(1f) { EmergencyScreen(emergency, { fix }, EmergencyLocation(LocationAccess.PRECISE), actions) }
        rule.onNodeWithText("Suche GPS-Signal", substring = true).assertIsDisplayed()
        fix = first
        rule.mainClock.advanceTimeBy(2_000)
        rule.onNodeWithText("N 50,36000°").assertIsDisplayed()
        rule.onNodeWithText("O 6,95000°").assertIsDisplayed()
        rule.onNodeWithText("Genauigkeit ± 8 m").assertIsDisplayed()
    }

    @Test
    fun namesPlaceRescuePointAndDefibrillatorFromHere() {
        found(
            target(NearbyKind.RESCUE_POINT, 0.02, "5608-999"),
            target(NearbyKind.RESCUE_POINT, 0.01, "5608-528"),
            target(NearbyKind.DEFIBRILLATOR, -0.005, "Rathaus"),
        )
        show()
        // Adenau liegt nordwestlich vom Standort; für die Leitstelle zählt, wo man von Adenau aus ist.
        sees("Du bist 2,9 km südöstlich der Ortsmitte von Adenau")
        rule.onNodeWithText("Daun", substring = true).assertDoesNotExist()
        sees("Nummer 5608-528")
        sees("1,1 km von dir aus Richtung Nord")
        rule.onNodeWithText("5608-999", substring = true).assertDoesNotExist()
        sees("Rathaus")
        sees("560 m von dir aus Richtung Süd")
        sees("Ob man jederzeit herankommt, ist nicht bekannt.")
    }

    @Test
    fun rescuePointWithoutNumberPointsToTheSign() {
        found(target(NearbyKind.RESCUE_POINT, 0.01))
        show()
        sees("Sie steht auf dem Schild.")
    }

    @Test
    fun restrictedDeviceIsMarkedAndTheNextOneAdded() {
        found(
            target(NearbyKind.DEFIBRILLATOR, 0.001, "Firma", NearbyAccess.RESTRICTED),
            target(NearbyKind.DEFIBRILLATOR, 0.002, "Lager", NearbyAccess.RESTRICTED),
            target(NearbyKind.DEFIBRILLATOR, 0.004, "Bank", NearbyAccess.FREE),
        )
        show()
        sees("Firma")
        rule.onAllNodesWithText("Zugang eingeschränkt").fetchSemanticsNodes().let { assertEquals(1, it.size) }
        sees("Bank")
        rule.onNodeWithText("Lager").assertDoesNotExist()
    }

    private fun neverSaysThereIsNone(coverage: NearbyCoverage, @androidx.annotation.StringRes text: Int) {
        found(coverage = coverage)
        show()
        val shown = rule.onAllNodesWithText(context.getString(text))
        assertEquals("Rettungspunkt und Defibrillator", 2, shown.fetchSemanticsNodes().size)
        assertTrue(context.getString(text), "Es kann" in context.getString(text) && "Achte auf Schilder" in context.getString(text))
        for (claim in listOf("keine Rettungspunkte", "kein Rettungspunkt", "gibt es nicht", "gibt keinen")) {
            rule.onNodeWithText(claim, substring = true, ignoreCase = true).assertDoesNotExist()
        }
        callIsOnTop()
    }

    @Test
    fun completeMapWithoutTargetsIsNoProof() = neverSaysThereIsNone(NearbyCoverage.COMPLETE, R.string.safe_none_in_map)

    @Test
    fun incompleteMapWithoutTargetsSaysSo() = neverSaysThereIsNone(NearbyCoverage.PARTIAL, R.string.safe_partial_empty)

    @Test
    fun missingMapDataSaysSo() = neverSaysThereIsNone(NearbyCoverage.NONE, R.string.safe_no_data)

    @Test
    fun incompleteMapWarnsNextToTheTarget() {
        found(target(NearbyKind.RESCUE_POINT, 0.01, "5608-528"), coverage = NearbyCoverage.PARTIAL)
        show()
        sees("Nummer 5608-528")
        sees("Es kann einen näheren geben.")
    }

    @Test
    fun brokenMapDoesNotStopThePage() {
        broken = true
        show()
        callIsOnTop()
        sees("N 50,36000°")
        rule.onNodeWithText("Dafür fehlen hier die Kartendaten.").performScrollTo().assertIsDisplayed()
        assertEquals(2, rule.onAllNodesWithText(context.getString(R.string.safe_no_data)).fetchSemanticsNodes().size)
    }

    /** Nach dem Start steht hier die letzte bekannte Position, zum Beispiel von zu Hause. */
    @Test
    fun oldPositionWarnsAboveTheNumbersAndGuessesNothing() {
        found(target(NearbyKind.RESCUE_POINT, 0.01, "5608-528"))
        fix = fix!!.copy(timeMillis = 1_764_610_340_000L - 3 * 3_600_000)
        show()
        val warning = rule.onNodeWithText("Das ist kein aktueller Standort.", substring = true).assertIsDisplayed()
        val numbers = rule.onNodeWithText("N 50,36000°").fetchSemanticsNode()
        assertTrue("Warnung unter den Zahlen", warning.fetchSemanticsNode().boundsInRoot.top < numbers.boundsInRoot.top)
        sees("Suche GPS-Signal")
        sees("Nenne, was du siehst")
        rule.onNodeWithText("5608-528", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Adenau", substring = true).assertDoesNotExist()
    }

    @Test
    fun inexactPositionGuessesNoTarget() {
        found(target(NearbyKind.RESCUE_POINT, 0.01, "5608-528"))
        fix = fix!!.copy(accuracyM = 1_500f)
        show()
        sees("zu ungenau, um Rettungspunkt")
        sees("In der Gegend von Adenau")
        rule.onNodeWithText("5608-528", substring = true).assertDoesNotExist()
    }

    @Test
    fun hamletComesWithTheNextTownAndFarPlacesAreLeftOut() {
        val hamlet = MapPlace("Hof Berg", PlaceKind.HAMLET, GeoPoint(50.365, 6.95))
        assertEquals(listOf("Hof Berg", "Adenau"), EmergencyController.nearestPlaces(places.places + hamlet, here).map { it.name })
        assertEquals("Adenau 60 km weg", emptyList<MapPlace>(), EmergencyController.nearestPlaces(places.places, GeoPoint(50.9, 6.95)))
    }

    @Test
    fun unreadableMapIsNamedNextToThePlace() {
        places = places.copy(unreadable = maps)
        show()
        sees("Du bist 2,9 km südöstlich der Ortsmitte von Adenau")
        sees("Es kann einen näheren Ort geben.")
    }

    @Test
    fun buttonsOpenPhoneAndSmsAndNameAMissingApp() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val started = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        assertNull(activity.openEmergencyCall())
        assertEquals(Intent.ACTION_DIAL to "tel:112", started.nextStartedActivity.let { it.action to it.dataString })
        activity.openLocationSms(fix!!, CoordinateStyle.DECIMAL)
        assertEquals(Intent.ACTION_SENDTO, started.nextStartedActivity.action)
        started.checkActivities(true) // jetzt fehlt jede App
        assertEquals(R.string.safe_no_phone_app, activity.openEmergencyCall())
    }

    @Test
    fun missingPhoneAppIsShownBelowTheButton() {
        show()
        rule.runOnIdle { emergency.notice = R.string.safe_no_phone_app }
        rule.onNodeWithText("Öffne es selbst und wähle 112.", substring = true).assertIsDisplayed()
    }

    @Test
    fun approximateLocationWarnsAndGuessesNoTarget() {
        found(target(NearbyKind.RESCUE_POINT, 0.01, "5608-528"))
        show(EmergencyLocation(LocationAccess.APPROXIMATE))
        sees("mehrere Kilometer daneben")
        rule.onNodeWithText("Nummer 5608-528").assertDoesNotExist()
        rule.onNodeWithText("Einstellungen öffnen").performScrollTo().performClick()
        assertEquals(listOf("App-Einstellungen"), called)
    }

    /** Der Empfänger sieht die Warnung auf dem Bildschirm nicht (Prüfer TF-SAFE). */
    @Test
    fun smsSaysWhenThePositionIsOnlyApproximate() {
        fun text(accuracyM: Float?) = locationText(context, fix!!.copy(accuracyM = accuracyM), CoordinateStyle.DECIMAL, nowMillis = fix!!.timeMillis)
        val warning = "Achtung, nur ungefährer Standort. Er kann weit daneben liegen."
        assertTrue(text(1_500f), text(1_500f).startsWith(warning))
        for (exact in listOf(8f, 200f, null)) assertFalse(text(exact), warning in text(exact))
    }

    @Test
    fun smsCarriesTheLocationWithoutRecipient() {
        show()
        rule.onNodeWithText("Standort per SMS teilen").performScrollTo().performClick()
        assertEquals(listOf("SMS 50.36"), called)
        val sms = locationSmsIntent(context, fix!!, CoordinateStyle.DECIMAL)
        assertEquals(Intent.ACTION_SENDTO, sms.action)
        assertEquals("smsto:", sms.dataString)
        val text = sms.getStringExtra("sms_body")!!
        assertTrue(text, "50.36000, 6.95000" in text && "Genauigkeit ± 8 m" in text)
    }

    @Test
    fun everythingIsReachableAtLargeFont() {
        found(target(NearbyKind.RESCUE_POINT, 0.01, "5608-528"))
        show(fontScale = 2f)
        callIsOnTop()
        sees("Nummer 5608-528")
        rule.onNodeWithText("Standort per SMS teilen").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        sees("ohne SIM-Karte geht es nicht.")
        callIsOnTop()
    }

    @Test
    fun readsAgainOnlyAfterMovingOrWithOtherMaps() {
        emergency.open()
        emergency.update(here)
        emergency.update(GeoPoint(here.lat + 0.0002, here.lon)) // 22 m
        assertEquals(1, readAt.size)
        emergency.update(GeoPoint(here.lat + 0.001, here.lon)) // 111 m
        assertEquals(2, readAt.size)
        assertEquals("Ortsliste nur einmal", 1, placeReads)
        maps = maps + File("hunsrueck.map")
        emergency.update(GeoPoint(here.lat + 0.001, here.lon))
        assertEquals(3, readAt.size)
        assertEquals(2, placeReads)
        emergency.close()
        assertNull(emergency.targets)
        emergency.update(here)
        assertEquals("geschlossen liest nichts", 3, readAt.size)
    }

    /** Lesen, das erst endet, wenn der Test es sagt. [duringRead] läuft mitten im Lesen und darf es scheitern lassen. */
    private inner class Held {
        private val waiting = ArrayDeque<Runnable>()
        var now by mutableStateOf(1_764_610_340_000L)
        var fix by mutableStateOf<LocationFix?>(null)
        var duringRead: () -> Unit = {}
        val answers = mutableMapOf<GeoPoint, NearbyResult>()
        val controller = EmergencyController(
            scope = CoroutineScope(Dispatchers.Main), // wie in der App: ein Ergebnis kommt erst über die Warteschlange an
            maps = { maps },
            readTargets = { _, at -> duringRead(); answers.getValue(at) },
            readPlaces = { duringRead(); places },
            io = object : CoroutineDispatcher() {
                override fun dispatch(context: CoroutineContext, block: Runnable) {
                    waiting += block
                }
            },
        )

        fun show() {
            controller.open()
            rule.show(1f) { EmergencyScreen(controller, { fix }, EmergencyLocation(LocationAccess.PRECISE), actions, nowMillis = now) }
        }

        /** Alles, was jetzt wartet, zu Ende lesen; dabei neu Begonnenes wartet weiter. */
        fun finishReads() {
            rule.runOnIdle { repeat(waiting.size) { waiting.removeFirst().run() } }
            rule.waitForIdle()
        }

        fun tick() {
            rule.runOnIdle { now += 1_000 }
            rule.waitForIdle()
        }

        fun moveTo(at: GeoPoint, accuracyM: Float = 8f) {
            rule.runOnIdle { fix = LocationFix(at, accuracyM, now) }
            rule.waitForIdle()
        }
    }

    private val home = GeoPoint(50.54, 6.95) // 20 km nördlich
    private fun rescueNear(at: GeoPoint, number: String) = NearbyResult(
        listOf(NearbyPlace(number, NearbyKind.RESCUE_POINT, number, GeoPoint(at.lat + 0.01, at.lon), 1.0, 0.0, NearbyAccess.UNKNOWN)),
        NearbyCoverage.COMPLETE, emptyList(),
    )

    private fun seen(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size
    private val reading = "Wird in der Karte gesucht"

    /** Seite auf mit der letzten Position von zu Hause, dort gelesen, dann der erste GPS-Punkt [here]; dessen Lesen hängt. */
    private fun firstFixAfterHome(
        atHome: NearbyResult,
        homeAccuracyM: Float = 8f,
        homeAgeMs: Long = 3 * 3_600_000L,
        shownAtHome: String? = null,
    ) = Held().apply {
        answers[home] = atHome
        answers[here] = rescueNear(here, "HIER-2")
        fix = LocationFix(home, homeAccuracyM, now - homeAgeMs)
        show()
        finishReads()
        shownAtHome?.let { assertEquals("Gegenprobe zu Hause: $it", 2, seen(it)) }
        moveTo(here)
    }

    @Test
    fun targetsOfTheOldPlaceAreNotShownAtTheFirstFix() {
        val page = firstFixAfterHome(rescueNear(home, "ZUHAUSE-1"))
        assertEquals("Nummer von zu Hause", 0, seen("ZUHAUSE-1"))
        assertEquals("beide Ziele", 2, seen(reading))
        assertEquals("Ort gilt sofort", 1, seen("südöstlich der Ortsmitte von Adenau"))
        page.finishReads()
        assertEquals(1, seen("Nummer HIER-2"))
        assertEquals(0, seen(reading))
    }

    @Test
    fun targetsAreReadAgainWhenAnInexactPositionTurnsExact() {
        val page = firstFixAfterHome(rescueNear(home, "ZUHAUSE-1"), homeAccuracyM = 1_500f, homeAgeMs = 0)
        assertEquals(0, seen("ZUHAUSE-1"))
        assertEquals(2, seen(reading))
        page.finishReads()
        assertEquals(1, seen("Nummer HIER-2"))
    }

    private fun claimStaysWithItsPlace(coverage: NearbyCoverage, @androidx.annotation.StringRes claim: Int) {
        val page = firstFixAfterHome(NearbyResult(emptyList(), coverage, emptyList()), homeAgeMs = 0, shownAtHome = context.getString(claim))
        assertEquals(context.getString(claim), 0, seen(context.getString(claim)))
        assertEquals(2, seen(reading))
        page.finishReads()
        assertEquals(1, seen("Nummer HIER-2"))
    }

    @Test
    fun emptyResultOfTheOldPlaceIsNotShown() = claimStaysWithItsPlace(NearbyCoverage.COMPLETE, R.string.safe_none_in_map)

    @Test
    fun incompleteResultOfTheOldPlaceIsNotShown() = claimStaysWithItsPlace(NearbyCoverage.PARTIAL, R.string.safe_partial_empty)

    @Test
    fun missingDataOfTheOldPlaceIsNotShown() = claimStaysWithItsPlace(NearbyCoverage.NONE, R.string.safe_no_data)

    @Test
    fun jumpDuringTheReadDropsItsResult() {
        val page = Held()
        page.answers[home] = rescueNear(home, "ZUHAUSE-1")
        page.answers[here] = rescueNear(here, "HIER-2")
        page.moveTo(home)
        page.show()
        page.moveTo(here)
        page.finishReads() // erst jetzt endet das Lesen von zu Hause
        assertEquals(0, seen("ZUHAUSE-1"))
        assertEquals(2, seen(reading))
        page.tick()
        page.finishReads()
        assertEquals(1, seen("Nummer HIER-2"))
    }

    @Test
    fun resultStaysWhileRidingOnAndDistancesFollow() {
        val page = Held()
        val far = NearbyPlace("RAND", NearbyKind.DEFIBRILLATOR, "d", GeoPoint(here.lat + 0.0459, here.lon), 1.0, 0.0, NearbyAccess.FREE) // 5,1 km
        page.answers[here] = rescueNear(here, "HIER-2").let { it.copy(places = it.places + far) }
        val near = GeoPoint(here.lat + 0.0015, here.lon) // 167 m weiter
        page.answers[near] = page.answers.getValue(here)
        val beyond = GeoPoint(here.lat - 0.0025, here.lon) // 278 m von der gelesenen Stelle
        page.answers[beyond] = page.answers.getValue(here)
        page.moveTo(here)
        page.show()
        page.finishReads()
        assertEquals(1, seen("1,1 km von dir aus"))
        assertEquals("weiter als 5 km", 0, seen("RAND"))
        assertEquals(1, seen("im Umkreis von 5 km keiner"))
        page.moveTo(near)
        assertEquals("Lesen läuft, altes Ergebnis gilt noch", 0, seen(reading))
        assertEquals(1, seen("950 m von dir aus"))
        assertEquals("jetzt unter 5 km", 1, seen("RAND"))
        page.moveTo(beyond)
        assertEquals(2, seen(reading))
    }

    @Test
    fun otherMapsHideWhatTheOldOnesSaid() {
        val page = Held()
        page.answers[here] = rescueNear(here, "ALT-1")
        page.moveTo(here)
        page.show()
        page.finishReads()
        assertEquals(1, seen("Nummer ALT-1"))
        rule.runOnIdle { maps = listOf(File("hunsrueck.map")) }
        rule.waitForIdle()
        assertEquals("noch vor dem nächsten Takt", 0, seen("ALT-1"))
        assertEquals("Ort und beide Ziele", 3, seen(reading))
        page.tick()
        page.finishReads()
        assertEquals(0, seen(reading))
    }

    @Test
    fun newVersionOfTheSameMapIsReadAgain() {
        val file = File.createTempFile("eifel", ".map").apply { deleteOnExit() }
        maps = listOf(file)
        val page = Held()
        page.answers[here] = rescueNear(here, "ALT-1")
        page.moveTo(here)
        page.show()
        page.finishReads()
        assertEquals(1, seen("Nummer ALT-1"))
        file.writeText("neue Fassung")
        page.answers[here] = rescueNear(here, "NEU-2")
        page.tick()
        assertEquals(0, seen("ALT-1"))
        assertEquals("Ort und beide Ziele", 3, seen(reading))
        page.finishReads()
        assertEquals(1, seen("Nummer NEU-2"))
    }

    /** Ein abgebrochenes Lesen endet als IOException; das neue läuft da noch. */
    private fun interruptedReadSaysNothing(restart: (Held) -> Unit) {
        val page = Held()
        page.answers[here] = rescueNear(here, "HIER-2")
        page.moveTo(here)
        page.show()
        page.duringRead = {
            page.duringRead = { throw IOException("abgebrochen") }
            restart(page)
            throw IOException("abgebrochen")
        }
        page.finishReads()
        assertEquals("Ort: neues Lesen läuft noch", 0, seen("Dafür fehlen hier die Kartendaten"))
        assertEquals("Ort und beide Ziele", 3, seen(reading))
        page.duringRead = {}
        page.finishReads()
        assertEquals(1, seen("südöstlich der Ortsmitte von Adenau"))
        assertEquals(1, seen("Nummer HIER-2"))
    }

    @Test
    fun readInterruptedByOtherMapsDoesNotReplaceThePlace() = interruptedReadSaysNothing {
        maps = listOf(File("hunsrueck.map"))
        it.controller.update(here)
    }

    @Test
    fun readInterruptedByClosingDoesNotReplaceTheNewOne() = interruptedReadSaysNothing {
        it.controller.close()
        it.controller.open()
        it.controller.update(here)
    }

    @Test
    fun textOfAnOldPositionStartsWithTheWarning() {
        val old = fix!! // gemessen 2025
        val warning = "Achtung, alter Standort vom ${LocationShare.time(old.timeMillis)}.\nMein Standort:"
        val sms = locationSmsIntent(context, old, CoordinateStyle.DECIMAL).getStringExtra("sms_body")!!
        assertTrue(sms, sms.startsWith(warning))
        assertTrue(sms, "50.36000, 6.95000" in sms)
        val shared = shareLocationIntent(context, old).getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.getStringExtra(Intent.EXTRA_TEXT)!!
        assertEquals("Teilen und SMS sagen dasselbe", sms, shared)
        val fresh = old.copy(timeMillis = System.currentTimeMillis())
        assertTrue(locationSmsIntent(context, fresh, CoordinateStyle.DECIMAL).getStringExtra("sms_body")!!.startsWith("Mein Standort:"))
    }

    @Test
    fun oldPositionCanStillBeSent() {
        fix = fix!!.copy(timeMillis = 1_764_610_340_000L - 3 * 3_600_000)
        show()
        rule.onNodeWithText("Standort per SMS teilen").performScrollTo().performClick()
        assertEquals(listOf("SMS 50.36"), called)
    }

    @Test
    fun staysOpenAfterRotation() {
        emergency.open()
        val saved = Bundle().also(emergency::saveState)
        emergency.close()
        emergency.restoreState(saved)
        assertTrue(emergency.isOpen)
        emergency.restoreState(null)
        assertFalse(emergency.isOpen)
    }
}

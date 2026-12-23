package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.points.FakeParkingPoints
import de.ctreitges.locuscraft.points.ParkingBlock
import de.ctreitges.locuscraft.points.ParkingSpot
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.show
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Parkplatz-Seite: ein Knopf zum Merken, danach der Weg zurück; was nicht geht, nennt den Grund. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ParkingScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val here = GeoPoint(50.36, 6.95)
    private var place by mutableStateOf(ParkingHere(LocationFix(here, 7.6f, 1_764_610_330_000L), block = null))
    private val called = mutableListOf<String>()
    private val library = FakeParkingPoints()
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())
    private val parking = ApplicationProvider.getApplicationContext<Context>().let {
        ParkingController(it.resources, scope, ParkingSpot(it), library, onHidden = {}, now = { 1_764_610_330_000L })
    }
    private val actions = ParkingActions(
        onGo = { car, from -> called += "Route ${from.lat} → ${car.lat}" },
        onCompass = { called += "Kompass ${it.lat}" },
        onAllowLocation = { called += "erlauben" },
        onOpenAppSettings = { called += "App-Einstellungen" },
        onLocationSettings = { called += "einschalten" },
    )

    @After
    fun stop() = scope.cancel()

    private fun show(fontScale: Float = 1f) {
        parking.start()
        parking.open()
        rule.show(fontScale) { ParkingScreen(parking, place, actions) }
    }

    private fun blocked(block: ParkingBlock, denied: Boolean = false) {
        place = ParkingHere(place.fix, block, denied)
    }

    private fun sees(text: String) = rule.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()

    private fun button(text: String) = rule.onNodeWithText(text).performScrollTo()

    private fun missing(text: String) = assertEquals(text, 0, rule.onAllNodesWithText(text).fetchSemanticsNodes().size)

    private fun tap(text: String) {
        button(text).performClick()
        rule.waitForIdle()
    }

    @Test
    fun parkThenFindBackThenCollect() {
        show()
        sees("auf ± 8 m genau")
        missing("Zum Auto")
        tap("Hier parke ich")
        sees("Parkplatz gemerkt")
        missing("Hier parke ich")
        // 0,01° nördlich sind 1,1 km: Das Auto steht jetzt im Süden.
        place = ParkingHere(LocationFix(GeoPoint(here.lat + 0.01, here.lon), 5f, 1_764_610_330_000L), block = null)
        rule.waitForIdle()
        sees("1,1 km von dir aus Richtung Süd")
        tap("Zum Auto")
        tap("Richtung im Kompass")
        assertEquals(listOf("Route 50.37 → 50.36", "Kompass 50.36"), called)
        tap("Auto abgeholt")
        sees("Der alte Punkt bleibt in der Bibliothek")
        button("Hier parke ich").assertIsEnabled()
        assertEquals(1, library.stored.value.size)
    }

    /** Ein Grad Breite sind rund 111 195 m. */
    private fun walkTo(meters: Double, accuracyM: Float?, block: ParkingBlock? = null) {
        place = ParkingHere(LocationFix(GeoPoint(here.lat + meters / 111_195, here.lon), accuracyM, 1_764_610_330_000L), block)
        rule.waitForIdle()
    }

    private fun says(text: String, not: String) {
        sees(text)
        assertEquals("$text, nicht $not", 0, rule.onAllNodesWithText(not, substring = true).fetchSemanticsNodes().size)
    }

    /** Abnahme F14: „0 m von dir aus Richtung Nord“, wenn man daneben steht. Näher als die Genauigkeit des Standorts gibt es keine Richtung. */
    @Test
    fun besideTheCarThereIsNoDirection() {
        show()
        tap("Hier parke ich")
        says("Du stehst am Auto.", not = "von dir aus")
        walkTo(12.0, accuracyM = 15f)
        says("Du stehst am Auto.", not = "von dir aus")
        walkTo(12.0, accuracyM = 6f)
        says("12 m von dir aus Richtung Süd", not = "Du stehst am Auto")
        walkTo(4.0, accuracyM = null)
        says("Du stehst am Auto.", not = "von dir aus")
        button("Zum Auto").assertIsEnabled()
    }

    /** Ein ungenauer Standort darf nicht behaupten, man sei schon da. */
    @Test
    fun farFromTheCarAnInexactPositionDoesNotClaimToBeThere() {
        show()
        tap("Hier parke ich")
        walkTo(40.0, accuracyM = 48f)
        says("40 m von dir aus Richtung Süd", not = "Du stehst am Auto")
        walkTo(3.0, accuracyM = 120f, block = ParkingBlock.TOO_INEXACT)
        says("3 m von dir aus Richtung Süd", not = "Du stehst am Auto")
    }

    @Test
    fun parkingWithoutAGoodPositionNamesTheReason() {
        blocked(ParkingBlock.NO_FIX)
        show()
        sees("Noch kein aktueller Standort")
        button("Hier parke ich").assertIsNotEnabled()
        place = ParkingHere(place.fix?.copy(accuracyM = 1_500f), ParkingBlock.TOO_INEXACT)
        rule.waitForIdle()
        sees("nur auf ± 1500 m genau")
        button("Hier parke ich").assertIsNotEnabled()
        blocked(ParkingBlock.APPROXIMATE)
        rule.waitForIdle()
        sees("genauen Standort")
        tap("Einstellungen öffnen")
        blocked(ParkingBlock.LOCATION_OFF)
        rule.waitForIdle()
        sees("Der Standort ist am Handy ausgeschaltet")
        tap("Standort einschalten")
        blocked(ParkingBlock.NOT_ALLOWED)
        rule.waitForIdle()
        tap("Standort erlauben")
        blocked(ParkingBlock.NOT_ALLOWED, denied = true)
        rule.waitForIdle()
        tap("Einstellungen öffnen")
        assertEquals(listOf("App-Einstellungen", "einschalten", "erlauben", "App-Einstellungen"), called)
        assertTrue(library.stored.value.isEmpty())
    }

    @Test
    fun wayToTheCarNamesTheReasonAndTheCompassStillWorks() {
        show()
        tap("Hier parke ich")
        blocked(ParkingBlock.NO_FIX)
        rule.waitForIdle()
        sees("dann geht „Zum Auto“")
        missing("von dir aus")
        button("Zum Auto").assertIsNotEnabled()
        tap("Richtung im Kompass")
        assertEquals(listOf("Kompass 50.36"), called)
    }

    /** Fürs Merken zu grob, für den Weg zurück nicht: „Zum Auto“ geht und sagt, wie ungenau der Start ist. */
    @Test
    fun anInexactPositionStillLeadsToTheCarAndSaysSo() {
        show()
        tap("Hier parke ich")
        place = ParkingHere(LocationFix(GeoPoint(here.lat + 0.01, here.lon), 120f, 1_764_610_330_000L), ParkingBlock.TOO_INEXACT)
        rule.waitForIdle()
        sees("nur auf ± 120 m genau. Die Route zum Auto beginnt vielleicht etwas daneben")
        missing("Das reicht hier nicht")
        sees("1,1 km von dir aus Richtung Süd")
        tap("Zum Auto")
        assertEquals(listOf("Route 50.37 → 50.36"), called)
    }

    /** Ohne Karte ist auch „Route planen“ gesperrt; merken und der Kompass gehen trotzdem. */
    @Test
    fun withoutAMapOnlyTheCompassLeadsToTheCar() {
        place = ParkingHere(place.fix, block = null, hasMap = false)
        show()
        tap("Hier parke ich")
        sees("„Zum Auto“ braucht eine Karte")
        button("Zum Auto").assertIsNotEnabled()
        tap("Richtung im Kompass")
        assertEquals(listOf("Kompass 50.36"), called)
    }

    @Test
    fun everythingIsReachableWithLargeText() {
        show(fontScale = 2f)
        button("Hier parke ich").assertIsDisplayed().assertHeightIsAtLeast(56.dp)
        tap("Hier parke ich")
        for (text in listOf("Zum Auto", "Richtung im Kompass", "Auto abgeholt")) button(text).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun openPageComesBackAfterARebuild() {
        val state = Bundle()
        parking.open()
        parking.saveState(state)
        parking.close()
        parking.restoreState(state)
        assertTrue(parking.isOpen)
        parking.restoreState(null)
        assertFalse(parking.isOpen)
    }
}

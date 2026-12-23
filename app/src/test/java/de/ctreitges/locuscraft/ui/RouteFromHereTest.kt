package de.ctreitges.locuscraft.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** „Route hierher“ und „Zum Auto“: immer ab dem Standort, eine geplante Route nie ohne Rückfrage. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RouteFromHereTest {
    @get:Rule
    val rule = createComposeRule()

    private val here = GeoPoint(50.36, 6.95)
    private val car = GeoPoint(50.37, 6.96)
    private val old = listOf(GeoPoint(50.1, 6.8), GeoPoint(50.2, 6.8), GeoPoint(50.3, 6.8))
    private val bench = WorkBench()
    private val planner = bench.planner
    private val route = bench.routeFromHere
    private var arrived = 0

    private fun start() = route.start(car, here) { arrived++ }

    private fun ask() {
        rule.show(1f) { RouteFromHereDialog(route) }
        rule.runOnIdle { start() }
        rule.onNodeWithText("Neue Route planen?").assertIsDisplayed()
        assertEquals("erst fragen", 0, arrived)
        assertEquals(old, planner.plan.points)
    }

    private fun tap(text: String) {
        rule.onNodeWithText(text).performClick()
        rule.waitForIdle()
        assertFalse(route.asking)
    }

    @Test
    fun withoutAPlanItStartsAtOnce() {
        start()
        assertFalse(route.asking)
        assertTrue(planner.active)
        assertEquals(listOf(here, car), planner.plan.points)
        assertEquals(1, arrived)
    }

    @Test
    fun anOpenPlanIsReplacedOnlyAfterAskingAndUndoBringsItBack() {
        planner.load(old, RoutingProfile.BIKE)
        ask()
        tap("Neue Route")
        assertEquals("beginnt am Standort, nicht am alten Start", listOf(here, car), planner.plan.points)
        assertEquals("Fortbewegung bleibt", RoutingProfile.BIKE, planner.plan.profile)
        assertEquals(1, arrived)
        rule.runOnIdle { planner.undo() }
        assertEquals(old, planner.plan.points)
    }

    @Test
    fun keepingLeavesTheOpenPlanAlone() {
        planner.load(old, RoutingProfile.HIKING)
        ask()
        tap("Alte behalten")
        assertEquals(old, planner.plan.points)
        assertEquals(0, arrived)
    }

    @Test
    fun aPlanPutAwayForTheNavigationIsAlsoAskedFor() {
        planner.load(old, RoutingProfile.HIKING)
        planner.suspendForNavigation()
        ask()
        tap("Alte behalten")
        assertFalse(planner.active)
        rule.runOnIdle { start() }
        tap("Neue Route")
        assertTrue(planner.active)
        assertEquals(listOf(here, car), planner.plan.points)
        rule.runOnIdle { planner.undo() }
        assertEquals(old, planner.plan.points)
    }

    /** So geht „Zum Auto“; Treffer und Ziel-Leiste nehmen den einzelnen Start (RouteStartTest). */
    @Test
    fun aSingleStartElsewhereIsNotUsedSilently() {
        planner.open()
        planner.tap(old.first())
        start()
        assertTrue(route.asking)
        route.replace()
        assertEquals(listOf(here, car), planner.plan.points)
    }
}

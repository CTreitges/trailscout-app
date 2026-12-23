package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.guide.NavigationReplace
import de.ctreitges.locuscraft.guide.WaitingTarget
import de.ctreitges.locuscraft.navigation.GuidanceRules
import de.ctreitges.locuscraft.navigation.GuidanceTarget
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.nio.file.Files

/** Planer und Navigation: Die geplante Route übersteht das Drehen (Befund M2), „Rückgängig“ und „Neues Ziel“. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PlannerHandoverTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = TestScope()

    private val start = GeoPoint(50.3434, 6.9524)
    private val via = GeoPoint(50.35, 6.96)
    private val end = GeoPoint(50.352, 6.97)
    private val route = listOf(start, via, end)

    private fun planner() = PlannerController(
        context = context,
        scope = scope,
        routing = RoutingData(context, scope, dir = Files.createTempDirectory("tiles").toFile()),
        saveRoute = { _, _, _ -> error("hier wird nichts gespeichert") },
        showPlan = { _, _, _ -> },
        shareFile = { _, _ -> },
        onMessage = {},
    )

    /** Drehen: alte Activity sichert, neue stellt her. */
    private fun rotated(old: PlannerController): PlannerController {
        val saved = Bundle().also(old::saveState)
        return planner().apply { restoreState(saved) }
    }

    @Test
    fun rotatingDuringNavigationKeepsTheRoute() {
        val before = planner().apply { load(route, RoutingProfile.BIKE); suspendForNavigation() }
        val after = rotated(before)
        assertFalse("die Navigation läuft noch, der Planer bleibt weggelegt", after.active)
        after.resumeAfterNavigation()
        assertTrue("nach der Navigation ist die Route wieder da", after.active)
        assertEquals(route, after.plan.points)
        assertEquals(RoutingProfile.BIKE, after.plan.profile)
    }

    @Test
    fun undoneAndSuspendedPlanSurvivesTwoRotations() {
        val planner = planner().apply { load(listOf(start, end), RoutingProfile.HIKING); tap(via); undo(); suspendForNavigation() }
        val after = rotated(rotated(planner)).apply { resumeAfterNavigation() }
        assertEquals(listOf(start, end), after.plan.points)
    }

    @Test
    fun openPlannerStaysOpenAfterRotating() {
        val after = rotated(planner().apply { load(route, RoutingProfile.HIKING) })
        assertTrue(after.active)
        assertEquals(route, after.plan.points)
    }

    /** Abnahme F17: Nach dem Drehen war „Geplante Route verwerfen?“ weg. */
    @Test
    fun closeQuestionSurvivesRotatingUntilItIsAnswered() {
        val asked = rotated(planner().apply { load(route, RoutingProfile.HIKING); requestClose() })
        assertTrue("die Rückfrage steht noch da", asked.confirmClose)
        assertEquals(route, asked.plan.points)
        asked.keepPlan()
        val kept = rotated(asked)
        assertFalse("„Weiter planen“ ist beantwortet", kept.confirmClose)
        assertEquals(route, kept.plan.points)
        val discarded = rotated(planner().apply { load(route, RoutingProfile.HIKING); requestClose() }).apply { close() }
        assertFalse(rotated(discarded).active)
    }

    /** Was nach dem Beenden kommen sollte (Messen, Rundtour), übersteht das Drehen nicht: Dann fragt der Planer beim nächsten Antippen neu. */
    @Test
    fun closeQuestionOnTheWayElsewhereIsAskedAgainAfterRotating() {
        val after = rotated(planner().apply { load(route, RoutingProfile.HIKING); requestClose { } })
        assertFalse(after.confirmClose)
        var measuring = false
        after.requestClose { measuring = true }
        assertTrue(after.confirmClose)
        after.close()
        assertTrue(measuring)
    }

    @Test
    fun emptyPlannerDoesNotComeBackAfterTheNavigation() {
        val planner = planner().apply { open(); suspendForNavigation(); resumeAfterNavigation() }
        assertFalse(planner.active)
    }

    @Test
    fun undoTakesBackEveryStep() {
        val planner = planner().apply { open() }
        assertFalse("nichts zurückzunehmen", planner.canUndo)
        route.forEach(planner::tap)
        planner.reverse()
        val reversed = planner.plan.points
        planner.backToStart()
        assertEquals(reversed + reversed.first(), planner.plan.points)
        planner.undo()
        assertEquals(reversed, planner.plan.points)
        planner.undo()
        assertEquals("Umkehren zurückgenommen", reversed.asReversed().toList(), planner.plan.points)
        planner.select(1)
        planner.deleteSelected()
        assertEquals(2, planner.plan.points.size)
        planner.undo()
        assertEquals("gelöschter Punkt ist wieder da", 3, planner.plan.points.size)
        repeat(3) { planner.undo() }
        assertEquals(emptyList<GeoPoint>(), planner.plan.points)
        assertFalse(planner.canUndo)
    }

    @Test
    fun closingStartsANewHistory() {
        val planner = planner().apply { load(route, RoutingProfile.HIKING); reverse(); close(); open() }
        assertFalse("verworfener Plan kommt nicht über „Rückgängig“ zurück", planner.canUndo)
    }

    /** „Neues Ziel“ während der Navigation: ab hier, nicht vom alten Start; der alte Plan ist nicht verloren. */
    @Test
    fun newDestinationDuringNavigationStartsHere() {
        val here = GeoPoint(50.36, 6.99)
        val target = GeoPoint(50.40, 7.01)
        val planner = planner().apply { load(route, RoutingProfile.BIKE); suspendForNavigation() }
        assertTrue(planner.useAsDestination(target, here))
        assertTrue(planner.active)
        assertEquals(listOf(here, target), planner.plan.points)
        assertEquals(RoutingProfile.BIKE, planner.plan.profile)
        planner.undo()
        assertEquals(route, planner.plan.points)
    }

    /** Nach dem Drehen baut die App alles neu; das ViewModel mit der Frage bleibt. */
    @Test
    fun questionToReplaceTheNavigationSurvivesRotation() {
        val track = GuidanceTarget.FollowTrack("Ahrsteig", listOf(start, end), GuidanceRules.FOOT)
        val kept = WaitingTarget()
        val begun = mutableListOf<GuidanceTarget>()
        NavigationReplace({ true }, kept.question) { error("die alte Activity ist weg") }.start(track)
        val rotated = NavigationReplace({ true }, kept.question) { begun += it }
        assertEquals(track, rotated.asking)
        rotated.confirm()
        assertEquals(listOf<GuidanceTarget>(track), begun)
        assertNull(rotated.asking)
    }

    @Test
    fun runningNavigationIsOnlyReplacedAfterAYes() {
        val track = GuidanceTarget.FollowTrack("Ahrsteig", listOf(start, end), GuidanceRules.FOOT)
        val begun = mutableListOf<GuidanceTarget>()
        var running = true
        val replace = NavigationReplace({ running }) { begun += it }
        replace.start(track)
        assertEquals("die alte läuft weiter, bis gefragt wurde", emptyList<GuidanceTarget>(), begun)
        assertEquals(track, replace.asking)
        replace.keep()
        replace.confirm() // verspäteter Tipp nach Nein
        assertEquals("Nein: die alte läuft weiter", emptyList<GuidanceTarget>(), begun)
        replace.start(track)
        replace.confirm()
        assertEquals(listOf<GuidanceTarget>(track), begun)
        running = false
        replace.start(track)
        assertEquals("ohne laufende Navigation ohne Frage", 2, begun.size)
        assertNull(replace.asking)
    }
}

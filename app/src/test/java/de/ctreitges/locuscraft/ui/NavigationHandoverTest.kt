package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.planner.OffRoad
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.nio.file.Files

/**
 * Review PR #23: „Navigation starten“ verwarf den ungespeicherten Plan (ohne Rückfrage); ein während der Navigation
 * geöffneter Planer lag unsichtbar unter der Navigationsleiste.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NavigationHandoverTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = AppDatabase.build(context, "handover-test.db")
    private val scope = TestScope()

    @After
    fun close() {
        db.close()
        context.deleteDatabase("handover-test.db")
    }

    private fun planner(
        showPlan: (List<GeoPoint>, List<OffRoad>, RoutePlan?) -> Unit = { _, _, _ -> },
    ) = PlannerController(
        context = context,
        scope = scope,
        routing = RoutingData(context, scope, dir = Files.createTempDirectory("tiles").toFile()),
        saveRoute = db.libraryDao()::saveRoute,
        showPlan = showPlan,
        shareFile = { _, _ -> },
        onMessage = {},
    )

    @Test
    fun planComesBackAfterTheNavigationEnds() {
        val planner = planner()
        val points = listOf(GeoPoint(50.3434, 6.9524), GeoPoint(50.35, 6.96), GeoPoint(50.352, 6.97))
        planner.load(points, RoutingProfile.BIKE)
        planner.suspendForNavigation()
        assertFalse("während der Navigation ist der Planer zu", planner.active)
        planner.resumeAfterNavigation()
        assertTrue(planner.active)
        assertEquals(points, planner.plan.points)
        assertEquals(RoutingProfile.BIKE, planner.plan.profile)
    }

    /** Kartenschnittstelle (Mapsforge Teil 1): der Planer sagt der Karte, was zu zeigen ist — weggelegt nichts. */
    @Test
    fun planIsShownOnTheMapAndHiddenWhileSuspended() {
        val shown = mutableListOf<RoutePlan?>()
        val planner = planner { _, _, plan -> shown += plan }
        val points = listOf(GeoPoint(50.3434, 6.9524), GeoPoint(50.35, 6.96))
        planner.load(points, RoutingProfile.HIKING)
        assertEquals(points, shown.last()?.points)
        planner.suspendForNavigation()
        assertNull("weggelegter Plan steht nicht auf der Karte", shown.last())
        planner.resumeAfterNavigation()
        assertEquals(points, shown.last()?.points)
    }

    @Test
    fun resumeWithoutSuspendDoesNothing() {
        val planner = planner()
        planner.resumeAfterNavigation()
        assertFalse(planner.active)
    }

    @Test
    fun openingThePlannerDuringNavigationDropsTheSuspendedHandover() {
        val planner = planner()
        planner.load(listOf(GeoPoint(50.3434, 6.9524), GeoPoint(50.35, 6.96)), RoutingProfile.HIKING)
        planner.suspendForNavigation()
        planner.open() // z. B. Koordinaten „Als Ziel“ während der Navigation
        planner.close()
        planner.resumeAfterNavigation()
        assertFalse("ausdrücklich geschlossen bleibt zu", planner.active)
    }
}

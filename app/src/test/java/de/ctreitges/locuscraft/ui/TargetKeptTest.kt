package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Das markierte Ziel geht nicht verloren und steht keiner Arbeit im Weg (Prüfungen TF-MAPPOINT 1 und TF-ROUNDUI 2). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class TargetKeptTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var bench by mutableStateOf(WorkBench())
    private val a = GeoPoint(50.34, 6.95)
    private val b = GeoPoint(50.35, 6.95)
    private val goal = GeoPoint(50.352, 6.97)

    private fun show() = rule.setContent { bench.Screen() }
    private fun ui(action: () -> Unit) {
        rule.runOnUiThread(action)
        rule.waitForIdle()
    }
    private fun assertInBar(text: String) =
        rule.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG))).assertIsDisplayed()

    private fun points() = bench.planner.plan.points

    /** Ohne Standort „Route planen“: Das Ziel wartet; der erste Tipp ist der Start. */
    private fun waitingTargetThenStart() {
        show()
        ui {
            bench.here = null
            bench.coords.showFound(goal, "Nürburg")
            bench.planRoute()
        }
        ui {
            bench.tapMap(a)
            bench.finish()
        }
        assertEquals(listOf(a, goal), points())
    }

    @Test
    fun undoAfterANavigationLetsTheTargetWaitAgain() {
        waitingTargetThenStart()
        ui(bench::startNavigation)
        assertNull("beim Navigieren ist kein Ziel markiert", bench.coords.marked)
        ui(bench::endNavigation)
        assertEquals("der Plan ist wieder da", listOf(a, goal), points())
        assertNull(bench.coords.target)
        ui(bench.planner::undo)
        assertEquals(emptyList<GeoPoint>(), points())
        assertEquals("das Ziel wartet wieder", goal, bench.coords.marked)
        ui { bench.tapMap(b) }
        assertEquals("und kommt zum nächsten Start", listOf(b, goal), points())
    }

    @Test
    fun aDeletedTargetStaysDeletedWhenTheStartIsDeletedToo() {
        waitingTargetThenStart()
        for (index in listOf(1, 0)) ui {
            bench.planner.select(index)
            bench.planner.deleteSelected()
        }
        assertEquals(emptyList<GeoPoint>(), points())
        assertNull("nichts ist mehr markiert", bench.coords.marked)
        ui { bench.tapMap(b) }
        assertEquals("der neue Start bleibt allein", listOf(b), points())
        ui {
            repeat(4) { bench.planner.undo() }
        }
        assertEquals("ganz zurück wartet das Ziel wieder", goal, bench.coords.marked)
    }

    /** Beide Arbeiten: Beginn, Zeichen in der Leiste, Wirkung eines Tipps, Ende. */
    private inner class Work(val name: String, val label: String, val begin: () -> Unit, val end: () -> Unit, val tapped: () -> GeoPoint?)

    private val works = listOf(
        Work("Messen", "Fertig", { bench.works.toMeasure() }, { bench.works.backFromOther() }) { bench.measure.state.points.singleOrNull() },
        Work("Rundtour", "Suchen", { bench.works.toRound() }, { bench.works.backFromOther() }) { bench.round.mapStart },
    )

    private fun assertWorkInFront(work: Work, what: String) {
        assertInBar(work.label)
        ui { bench.tapMap(a) }
        assertEquals("${work.name}, $what: Tippen wirkt", a, work.tapped())
        assertEquals("${work.name}, $what: das Ziel bleibt auf der Karte", goal, bench.coords.marked)
        ui(work.end)
        assertEquals("${work.name}, $what: danach ist es wieder da", goal, bench.coords.target)
        assertEquals("Nürburg", bench.coords.label)
        assertInBar("Als Start")
    }

    @Test
    fun aMarkedTargetStepsAsideForMeasuringAndRoundTrips() {
        show()
        for (work in works) {
            ui {
                bench = WorkBench()
                bench.coords.showFound(goal, "Nürburg")
            }
            ui(work.begin)
            assertWorkInFront(work, "markiert")
        }
    }

    @Test
    fun aWaitingTargetStepsAsideForMeasuringAndRoundTrips() {
        show()
        for (work in works) {
            ui {
                bench = WorkBench()
                bench.here = null
                bench.coords.showFound(goal, "Nürburg")
                bench.planRoute()
            }
            ui(work.begin)
            assertWorkInFront(work, "wartend")
        }
    }

    /** Die Arbeit läuft schon, ein Treffer liegt davor: Der Eintrag im Menü holt sie nach vorn. */
    @Test
    fun choosingTheRunningWorkAgainBringsItToTheFront() {
        show()
        for (work in works) {
            ui {
                bench = WorkBench()
                work.begin()
                bench.coords.showFound(goal, "Nürburg")
            }
            assertInBar("Als Start")
            ui(work.begin)
            assertWorkInFront(work, "läuft schon")
        }
    }

    @Test
    fun theTargetSurvivesRotatingAndTheFoundRound() {
        show()
        ui {
            bench.calculator.rounds += sampleRound(WorkBench.HERE, 9_400, 0)
            bench.coords.showFound(goal, "Nürburg")
            bench.works.toRound()
        }
        ui {
            val saved = Bundle().also(bench.coords::saveState)
            bench = bench.rotated()
            bench.coords.restoreState(saved)
        }
        ui {
            bench.round.search()
            bench.finish()
        }
        assertTrue(bench.planner.state is PlanState.Ready)
        assertNull("die Runde ist zu sehen, nicht das Ziel", bench.coords.target)
        ui(bench.planner::close)
        assertEquals("nach dem Planer ist es wieder da", goal, bench.coords.target)
        assertEquals("Nürburg", bench.coords.label)
    }

    @Test
    fun planningAfterMeasuringTakesTheTargetAlong() {
        show()
        ui {
            bench.coords.showFound(goal, "Nürburg")
            bench.works.toMeasure()
        }
        ui(bench::planRoute)
        assertEquals(listOf(WorkBench.HERE, goal), points())
        assertNull(bench.coords.marked)
    }
}

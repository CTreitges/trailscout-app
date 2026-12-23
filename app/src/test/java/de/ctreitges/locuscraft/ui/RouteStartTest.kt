package de.ctreitges.locuscraft.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.share.LocationShare
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Beginnt eine Route an einer alten oder groben Position, steht das auf der Karte; eine frische sagt nichts. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RouteStartTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var bench by mutableStateOf(WorkBench())
    private val here = WorkBench.HERE
    private val place = WorkBench.PLACE
    private val a = GeoPoint(50.34, 6.95)
    private val b = GeoPoint(50.35, 6.95)
    private val oldText = "Dein Standort ist nicht aktuell. Die Route beginnt dort, wo du zuletzt warst (${LocationShare.time(WorkBench.FIX_TIME)} Uhr)."

    /** Nach dem Drehen baut sich wie in der App alles neu auf. */
    private fun show() = rule.setContent { key(bench) { bench.Screen() } }
    private fun tap(text: String) = rule.onNodeWithText(text).performScrollTo().performClick()
    private fun inBar(text: String) = rule.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG))).performClick()
    private fun count(text: String): Int {
        rule.waitForIdle()
        return rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size
    }

    /** Geht den Weg erst mit alter, dann mit frischer Position; [between] räumt dazwischen auf. */
    private fun saysOnlyWhenOld(between: () -> Unit = { bench.planner.close() }, go: () -> Unit) {
        show()
        bench.old = true
        go()
        rule.waitForIdle()
        assertEquals("beginnt am Standort", here, start())
        rule.onNodeWithText(oldText).assertIsDisplayed()
        rule.runOnIdle(between)
        bench.old = false
        go()
        assertEquals("frisch: kein Hinweis", 0, count("nicht aktuell"))
        assertEquals(here, start())
    }

    private fun start(): GeoPoint? = bench.planner.plan.points.firstOrNull() ?: bench.calculator.wishes.lastOrNull()?.start

    @Test
    fun routeToAFoundPlaceSaysThatTheStartIsOld() = saysOnlyWhenOld {
        bench.search.openSearch()
        rule.onNode(hasSetTextAction()).performTextReplacement(WorkBench.PLACE_NAME)
        tap("Suchen")
        rule.onAllNodesWithText(WorkBench.PLACE_NAME)[1].performScrollTo().performClick() // [0] ist das Suchfeld
        tap("Route hierher")
    }

    @Test
    fun routeFromTheTargetBarSaysThatTheStartIsOld() = saysOnlyWhenOld {
        rule.runOnIdle { bench.coords.showFound(place, null) }
        inBar("Route hierher")
    }

    @Test
    fun planningWithAMarkedTargetSaysThatTheStartIsOld() = saysOnlyWhenOld {
        rule.runOnIdle {
            bench.coords.showFound(place, null)
            bench.planRoute()
        }
    }

    @Test
    fun startingHereInThePlannerSaysThatTheStartIsOld() = saysOnlyWhenOld(between = {}) {
        rule.runOnIdle {
            if (!bench.planner.active) bench.planner.open()
            bench.planner.actions({ bench.here }, bench.startHint).onUseLocation()
        }
    }

    @Test
    fun theRoundTripSaysThatTheStartIsOldWhileItSearches() = saysOnlyWhenOld {
        rule.runOnIdle {
            bench.calculator.rounds += sampleRound(here, 9_400, 0)
            bench.round.open()
            bench.round.search()
            assertEquals(RoundState.Searching, bench.round.state)
        }
        assertEquals("schon beim Suchen", if (bench.old) 1 else 0, count(oldText))
        rule.runOnIdle { bench.finish() }
    }

    @Test
    fun aRoundFromAPlaceOnTheMapDoesNotMentionTheLocation() {
        show()
        bench.old = true
        rule.runOnIdle {
            bench.round.open()
            bench.round.tapMap(a, null)
            bench.round.search()
        }
        assertEquals(0, count("nicht aktuell"))
    }

    /** Ein leerer Planer ohne Ziel hat noch keinen Start. */
    @Test
    fun planningWithoutATargetSaysNothingYet() {
        show()
        bench.old = true
        rule.runOnIdle { bench.planRoute() }
        assertEquals(0, count("nicht aktuell"))
    }

    /** „Route hierher“ in der Ziel-Leiste änderte einen offenen Plan ohne Frage. */
    @Test
    fun theTargetBarAsksBeforeReplacingAPlan() {
        show()
        rule.runOnIdle {
            bench.planner.load(listOf(a, b), RoutingProfile.HIKING)
            bench.finish()
            bench.coords.showFound(place, null)
        }
        inBar("Route hierher")
        rule.waitForIdle()
        assertEquals("erst fragen", listOf(a, b), bench.planner.plan.points)
        rule.onNodeWithText("Alte behalten").performClick()
        rule.waitForIdle()
        assertEquals("Nein: Plan unverändert", listOf(a, b), bench.planner.plan.points)
        assertTrue("kein neuer Schritt", !bench.planner.canUndo)
        assertEquals("Ziel bleibt markiert", place, bench.coords.target)
        inBar("Route hierher")
        rule.onNodeWithText("Neue Route").performClick()
        rule.waitForIdle()
        assertEquals(listOf(here, place), bench.planner.plan.points)
        assertEquals(null, bench.coords.target)
        rule.runOnIdle { bench.planner.undo() }
        assertEquals("Rückgängig holt den alten Plan", listOf(a, b), bench.planner.plan.points)
    }

    private fun toTheCar() = rule.runOnIdle {
        val car = PointEntity(id = 1, name = "Parkplatz", lat = place.lat, lon = place.lon, symbol = "PARKING", folderId = null, createdAtMillis = 0)
        routeToCar(car, here, bench.parking, bench.coords, bench.routeFromHere) { bench.messages.say(null) }
        bench.finish()
    }

    @Test
    fun theWayToTheCarSaysThatTheStartIsInexact() {
        show()
        bench.accuracyM = 120f
        toTheCar()
        assertEquals(listOf(here, place), bench.planner.plan.points)
        assertEquals(1, count("Dein Standort ist gerade nur auf ± 120 m genau. Die Route zum Auto beginnt vielleicht etwas daneben."))
        rule.runOnIdle { bench.planner.close() }
        bench.accuracyM = 8f
        toTheCar()
        assertEquals(0, count("Dein Standort ist"))
    }

    @Test
    fun oldAndInexactIsOneSentence() {
        show()
        bench.old = true
        bench.accuracyM = 120f
        toTheCar()
        assertEquals(1, count("Dein Standort ist"))
        rule.onNodeWithText(oldText).assertIsDisplayed()
    }

    /** Der Start-Hinweis räumt nur sich selbst weg, nicht etwa „Rückgängig“ zu einem Punkt. */
    @Test
    fun aFreshStartKeepsOtherMessages() {
        show()
        rule.runOnIdle {
            bench.messages.say("Punkt gespeichert")
            bench.planner.open()
            bench.planner.actions({ bench.here }, bench.startHint).onUseLocation()
        }
        assertEquals(1, count("Punkt gespeichert"))
    }

    /** „Ab hier“ mit alter Position; der Hinweis steht da. */
    private fun startHereOld() {
        show()
        bench.old = true
        rule.runOnIdle {
            bench.planner.open()
            bench.planner.actions({ bench.here }, bench.startHint).onUseLocation()
        }
        assertEquals("Vorbedingung", 1, count(oldText))
    }

    private fun goneAfter(what: String, step: () -> Unit) {
        rule.runOnIdle(step)
        assertEquals(what, 0, count("Dein Standort ist"))
    }

    @Test
    fun theHintGoesWhenThePlannerCloses() {
        startHereOld()
        goneAfter("ohne Route") { bench.planner.close() }
    }

    @Test
    fun theHintGoesWithAnotherStart() {
        startHereOld()
        goneAfter("anderer Start") { bench.planner.useAsStart(a) }
    }

    @Test
    fun theHintGoesWhenUndoTakesTheStartBack() {
        startHereOld()
        goneAfter("Start zurückgenommen") { bench.planner.undo() }
    }

    @Test
    fun theHintGoesWhenTheRoundTripCloses() {
        show()
        bench.old = true
        rule.runOnIdle {
            bench.round.open()
            bench.round.search()
        }
        assertEquals("Vorbedingung", 1, count(oldText))
        goneAfter("Rundtour zu") { bench.round.close() }
    }

    @Test
    fun theInexactHintGoesWhenThePlannerCloses() {
        show()
        bench.accuracyM = 120f
        toTheCar()
        assertEquals("Vorbedingung", 1, count("nur auf ± 120 m genau"))
        goneAfter("ohne Route") { bench.planner.close() }
    }

    /** Die Route beginnt weiter an der alten Stelle, auch wenn der Standort wieder frisch ist oder ein Ziel dazukommt. */
    @Test
    fun theHintStaysWhileTheRouteStartsThere() {
        startHereOld()
        rule.runOnIdle {
            bench.old = false
            bench.messages.onLocationChanged(FollowState.FOLLOWING, FixState.FRESH, LocationAccess.PRECISE)
            bench.planner.tap(a)
            bench.finish()
        }
        assertEquals("gleicher Start", 1, count(oldText))
        rule.runOnIdle { bench.planner.suspendForNavigation() }
        assertEquals("für die Navigation weggelegt", 1, count(oldText))
    }

    @Test
    fun theEndOfTheRouteKeepsOtherMessages() {
        startHereOld()
        rule.runOnIdle { bench.messages.say("Punkt gespeichert") }
        rule.runOnIdle { bench.planner.close() }
        assertEquals(1, count("Punkt gespeichert"))
    }

    /** Eine Meldung, die Stehendes behält, nimmt den Hinweis nicht mit; darin ginge er nie mehr weg. */
    @Test
    fun aMessageThatKeepsTheStandingOneDropsTheHint() {
        startHereOld()
        rule.runOnIdle { bench.messages.say("Punkt gespeichert", keepStanding = true) }
        goneAfter("in anderer Meldung") { bench.planner.close() }
        assertEquals(1, count("Punkt gespeichert"))
    }

    private fun askInTheTargetBar() {
        show()
        rule.runOnIdle {
            bench.planner.load(listOf(a, b), RoutingProfile.HIKING)
            bench.finish()
            bench.coords.showFound(place, null)
        }
        inBar("Route hierher")
        rule.waitForIdle()
    }

    @Test
    fun aPositionThatGetsOldWhileTheQuestionStandsIsSaid() {
        askInTheTargetBar()
        bench.old = true
        rule.onNodeWithText("Neue Route").performClick()
        assertEquals(1, count(oldText))
        assertEquals(here, start())
    }

    /** Während der Frage kommt eine neue Position: Die Route beginnt an der gemerkten, und deren Uhrzeit steht da. */
    @Test
    fun theHintNamesTheTimeOfThePositionTheRouteStartsAt() {
        askInTheTargetBar()
        bench.old = true
        bench.fixTime = WorkBench.FIX_TIME + 600_000
        bench.here = b
        rule.waitForIdle()
        rule.onNodeWithText("Neue Route").performClick()
        assertEquals(1, count(oldText))
        assertEquals(here, start())
    }

    @Test
    fun aPositionThatGetsOldWhileMeasuringIsAskedForIsSaid() {
        show()
        rule.runOnIdle {
            bench.works.toMeasure()
            listOf(a, b).forEach(bench::tapMap)
        }
        toTheCar()
        bench.old = true
        rule.onNodeWithText("Messen beenden").performClick()
        assertEquals(1, count(oldText))
        assertEquals(listOf(here, place), bench.planner.plan.points)
    }

    private fun routeHereFromTheSearch() {
        rule.runOnIdle { bench.search.openSearch() }
        rule.onNode(hasSetTextAction()).performTextReplacement(WorkBench.PLACE_NAME)
        tap("Suchen")
        rule.onAllNodesWithText(WorkBench.PLACE_NAME)[1].performScrollTo().performClick()
        tap("Route hierher")
        rule.waitForIdle()
    }

    private fun routeHereFromTheBar() {
        rule.runOnIdle { bench.coords.showFound(place, null) }
        inBar("Route hierher")
        rule.waitForIdle()
    }

    /** „Als Start“ an A, dann „Route hierher“ an B: A nach B ohne Frage; der Standort spielt keine Rolle, auch kein alter. */
    @Test
    fun aChosenStartGetsTheFoundPlaceAsTargetWithoutAsking() {
        show()
        bench.old = true
        for ((name, go) in listOf("Leiste" to ::routeHereFromTheBar, "Treffer" to ::routeHereFromTheSearch)) {
            rule.runOnIdle {
                bench.planner.close()
                bench.planner.useAsStart(a)
            }
            go()
            assertEquals("$name: ohne Frage", 0, count("Neue Route planen?"))
            assertEquals(name, listOf(a, place), bench.planner.plan.points)
            assertEquals("$name: Start nicht am Standort", 0, count("nicht aktuell"))
            assertEquals("$name: Ziel übernommen", null, bench.coords.target)
        }
    }

    @Test
    fun aLoneStartAtAnOldLocationIsSaid() {
        show()
        rule.runOnIdle { bench.planner.useAsStart(here) }
        bench.old = true
        routeHereFromTheBar()
        assertEquals(listOf(here, place), bench.planner.plan.points)
        assertEquals(1, count(oldText))
    }

    /** „Ab hier“ an alter Stelle, dann weitergegangen: Mit dem Ziel beginnt die Route immer noch dort. */
    @Test
    fun aKeptOldStartKeepsItsHintWhenTheTargetFollows() {
        startHereOld()
        bench.fixTime = WorkBench.FIX_TIME + 600_000
        rule.runOnIdle { bench.here = b }
        routeHereFromTheBar()
        assertEquals(listOf(here, place), bench.planner.plan.points)
        assertEquals(1, count(oldText))
    }

    @Test
    fun twoOrMorePointsStillAsk() {
        show()
        for (points in listOf(listOf(a, b), listOf(a, here, b))) for (go in listOf(::routeHereFromTheBar, ::routeHereFromTheSearch)) {
            rule.runOnIdle {
                bench.planner.load(points, RoutingProfile.HIKING)
                bench.finish()
            }
            go()
            assertEquals("${points.size} Punkte", 1, count("Neue Route planen?"))
            assertEquals(points, bench.planner.plan.points)
            rule.onNodeWithText("Alte behalten").performClick()
            rule.runOnIdle { bench.search.close() }
        }
    }

    /** „Zum Auto“ beginnt immer am Standort, auch bei einem einzelnen Start. */
    @Test
    fun theWayToTheCarAsksEvenWithALoneStart() {
        show()
        rule.runOnIdle { bench.planner.useAsStart(a) }
        toTheCar()
        rule.onNodeWithText("Neue Route").performClick()
        rule.waitForIdle()
        assertEquals(listOf(here, place), bench.planner.plan.points)
    }

    private fun rotate() {
        rule.runOnIdle { bench = bench.rotated() }
        rule.waitForIdle()
    }

    @Test
    fun afterRotatingTheHintStillGoesWithItsRoute() {
        startHereOld()
        rotate()
        assertEquals("gleicher Start", 1, count(oldText))
        goneAfter("ohne Route") { bench.planner.close() }
    }

    @Test
    fun afterRotatingTheHintGoesWithAnotherStart() {
        startHereOld()
        rotate()
        goneAfter("anderer Start") { bench.planner.useAsStart(a) }
    }

    /** Gedreht und weitergegangen: Mit dem Ziel beginnt die Route immer noch an der alten Stelle. */
    @Test
    fun afterRotatingAKeptOldStartKeepsItsHint() {
        startHereOld()
        rotate()
        bench.fixTime = WorkBench.FIX_TIME + 600_000
        rule.runOnIdle { bench.here = b }
        routeHereFromTheBar()
        assertEquals(listOf(here, place), bench.planner.plan.points)
        assertEquals(1, count(oldText))
    }

    /** Eine gefundene Runde ist nach dem Drehen ein Plan mit demselben Start. */
    @Test
    fun afterRotatingTheHintOfARoundGoesWithTheRound() {
        show()
        bench.old = true
        rule.runOnIdle {
            bench.calculator.rounds += sampleRound(here, 9_400, 0)
            bench.round.open()
            bench.round.search()
            bench.finish()
        }
        rotate()
        assertEquals("Runde beginnt dort", 1, count(oldText))
        goneAfter("Runde zu") { bench.planner.close() }
    }

    /** Drehen bricht die Suche ab und führt zur Auswahl zurück: Es gibt noch keine Route. */
    @Test
    fun rotatingWhileTheRoundIsSearchedTakesTheHintAway() {
        show()
        bench.old = true
        rule.runOnIdle {
            bench.round.open()
            bench.round.search()
        }
        assertEquals("Vorbedingung", 1, count(oldText))
        rotate()
        assertEquals(RoundState.Choosing, bench.round.state)
        assertEquals("ohne Route", 0, count("Dein Standort ist"))
    }

    @Test
    fun theHintComesBackWhenUndoBringsTheOldStartBack() {
        startHereOld()
        rule.runOnIdle {
            bench.planner.tap(a)
            bench.finish()
        }
        goneAfter("umgekehrt") { bench.planner.reverse() }
        rule.runOnIdle { bench.planner.undo() }
        assertEquals("nach „Umkehren“", 1, count(oldText))
        assertEquals("wieder am alten Start", here, start())
        goneAfter("anderer Start") { bench.planner.useAsStart(b) }
        rule.runOnIdle { bench.planner.undo() }
        assertEquals("nach „Als Start“", 1, count(oldText))
    }

    /** Ist der Planer zu, gehört der Satz zu nichts mehr, auch wenn später eine Route genau dort beginnt. */
    @Test
    fun aClosedPlannerForgetsTheHint() {
        startHereOld()
        goneAfter("ohne Route") { bench.planner.close() }
        goneAfter("gespeicherte Route") { bench.openInPlanner(listOf(here, b)) }
    }

    private fun closeHint() = rule.runOnIdle {
        val shown = checkNotNull(bench.shown).apply { ready = true }
        bench.messages.close(shown, NoticeConditions(), NoticeEffects())
    }

    @Test
    fun aClosedHintDoesNotComeBackForTheSameRoute() {
        startHereOld()
        closeHint()
        assertEquals("geschlossen", 0, count(oldText))
        rotate()
        assertEquals("gedreht", 0, count(oldText))
        routeHereFromTheBar()
        assertEquals(listOf(here, place), bench.planner.plan.points)
        assertEquals("Ziel dazu", 0, count(oldText))
        rule.runOnIdle { bench.planner.reverse() }
        rule.waitForIdle()
        rule.runOnIdle { bench.planner.undo() }
        assertEquals("Rückgängig", 0, count(oldText))
        rule.runOnIdle { bench.planner.close() }
        rule.runOnIdle {
            bench.planner.open()
            bench.planner.actions({ bench.here }, bench.startHint).onUseLocation()
        }
        assertEquals("neue Route sagt es wieder", 1, count(oldText))
    }
}

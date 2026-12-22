package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.navigation.Announcement.Kind
import de.ctreitges.locuscraft.navigation.NavFixtures.hint
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.TurnCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ansagetexte aus den Engine-Hinweisen und die Abstandsbänder, in denen sie fallen. */
class AnnouncementTest {
    private fun action(command: TurnCommand, exit: Int? = null) = AnnouncementTexts.action(hint(0, command, exit))

    @Test
    fun everyCommandHasOwnGermanTextOrIsSilent() {
        assertEquals("links abbiegen", action(TurnCommand.LEFT))
        assertEquals("leicht rechts abbiegen", action(TurnCommand.SLIGHT_RIGHT))
        assertEquals("scharf links abbiegen", action(TurnCommand.SHARP_LEFT))
        assertEquals("rechts halten", action(TurnCommand.KEEP_RIGHT))
        assertEquals("geradeaus weiter", action(TurnCommand.STRAIGHT))
        assertEquals("umkehren", action(TurnCommand.U_TURN))
        assertEquals("in Luftlinie weiter", action(TurnCommand.BEELINE))
        // Ziel sagt die Navigation selbst an; Unbekanntes und „abseits“ bleiben stumm
        listOf(TurnCommand.END, TurnCommand.OTHER, TurnCommand.OFF_ROUTE).forEach { assertNull(it.name, action(it)) }
        val spoken = TurnCommand.entries.mapNotNull { action(it) }
        assertEquals("jeder Befehl außer den stummen hat einen Text", TurnCommand.entries.size - 3, spoken.size)
    }

    @Test
    fun roundaboutExitIsSpokenAsWord() {
        assertEquals("im Kreisverkehr die zweite Ausfahrt nehmen", action(TurnCommand.ROUNDABOUT, 2))
        assertEquals("im Kreisverkehr die erste Ausfahrt nehmen", action(TurnCommand.ROUNDABOUT, 1))
        assertEquals("im Kreisverkehr Ausfahrt 12 nehmen", action(TurnCommand.ROUNDABOUT, 12))
        assertEquals("in den Kreisverkehr", action(TurnCommand.ROUNDABOUT, null))
    }

    @Test
    fun distancesAreRoundedAndGrammatical() {
        assertEquals("120 Metern", AnnouncementTexts.inDistance(118.4))
        assertEquals("10 Metern", AnnouncementTexts.inDistance(3.0)) // nie „0 Metern“
        assertEquals("90 Metern", AnnouncementTexts.inDistance(94.0))
        assertEquals("100 Metern", AnnouncementTexts.inDistance(96.0))
        assertEquals("250 Metern", AnnouncementTexts.inDistance(249.0))
        assertEquals("einem Kilometer", AnnouncementTexts.inDistance(980.0))
        assertEquals("1,5 Kilometern", AnnouncementTexts.inDistance(1540.0))
        assertEquals("2 Kilometern", AnnouncementTexts.inDistance(2010.0))
        assertEquals("9,6 Kilometer", AnnouncementTexts.length(9627.0))
        assertEquals("ein Kilometer", AnnouncementTexts.length(1000.0))
        assertEquals("800 Meter", AnnouncementTexts.length(812.0))
    }

    @Test
    fun sentencesForPreNowAndDisplay() {
        assertEquals("In 120 Metern links abbiegen.", AnnouncementTexts.pre("links abbiegen", 119.0))
        assertEquals("Jetzt links abbiegen.", AnnouncementTexts.now("links abbiegen"))
        assertEquals(
            "Jetzt links abbiegen, dann rechts abbiegen.",
            AnnouncementTexts.now("links abbiegen", "rechts abbiegen"),
        )
        assertEquals("Links abbiegen", AnnouncementTexts.label("links abbiegen"))
        assertEquals("Navigation gestartet. 1,5 Kilometer bis zum Ziel.", AnnouncementTexts.start(1500.0))
    }

    /** Pflicht „messkriterium“: Vorankündigung und Jetzt-Ansage fallen in festen Abstandsbändern. */
    private fun assertBands(profile: RoutingProfile) {
        val navigator = Navigator(NavFixtures.lRoute(profile))
        val rules = navigator.rules
        val turnAlong = 1000.0
        val steps = NavFixtures.walk(navigator, stepM = 2.0)
        val pre = steps.filter { s -> s.update.announcements.any { it.kind == Kind.PRE } }
        val now = steps.filter { s -> s.update.announcements.any { it.kind == Kind.NOW } }
        assertEquals(1, pre.size)
        assertEquals(1, now.size)
        val preDistance = turnAlong - pre.single().alongM
        val nowDistance = turnAlong - now.single().alongM
        assertTrue("Vorankündigung bei $preDistance m", preDistance in (rules.preAnnounceM - 2)..rules.preAnnounceM)
        assertTrue("Jetzt-Ansage bei $nowDistance m", nowDistance in (rules.nowM - 2)..rules.nowM)
        val preText = pre.single().update.announcements.single { it.kind == Kind.PRE }.text
        assertEquals("In ${AnnouncementTexts.inDistance(preDistance)} links abbiegen.", preText)
        assertEquals("Jetzt links abbiegen.", now.single().update.announcements.single { it.kind == Kind.NOW }.text)
    }

    @Test
    fun footBands() {
        assertBands(RoutingProfile.HIKING)
        assertEquals(120.0, GuidanceRules.FOOT.preAnnounceM, 0.0)
        assertEquals(20.0, GuidanceRules.FOOT.nowM, 0.0)
    }

    @Test
    fun bikeBands() {
        assertBands(RoutingProfile.BIKE)
        assertEquals(250.0, GuidanceRules.BIKE.preAnnounceM, 0.0)
        assertEquals(40.0, GuidanceRules.BIKE.nowM, 0.0)
    }

    @Test
    fun closeTurnsAreChained() {
        // 500 m Ost, links (Punkt 50), 30 m Nord, rechts (Punkt 53), 300 m Ost
        val points = NavFixtures.line(500.0 to 0.0, 0.0 to 30.0, 300.0 to 0.0)
        val route = NavFixtures.route(points, listOf(hint(50, TurnCommand.LEFT), hint(53, TurnCommand.RIGHT)))
        val all = NavFixtures.walk(Navigator(route)).flatMap { it.update.announcements }
        val turnTexts = all.filter { it.kind == Kind.PRE || it.kind == Kind.NOW }.map { it.text }
        assertEquals(
            listOf("In 120 Metern links abbiegen.", "Jetzt links abbiegen, dann rechts abbiegen.", "Jetzt rechts abbiegen."),
            turnTexts,
        )
    }

    @Test
    fun startDestinationAndArrivalOnce() {
        val all = NavFixtures.walk(Navigator(NavFixtures.lRoute())).flatMap { it.update.announcements }
        assertEquals(Kind.START, all.first().kind)
        assertEquals("Navigation gestartet. 1,5 Kilometer bis zum Ziel.", all.first().text)
        assertEquals(1, all.count { it.kind == Kind.DESTINATION_AHEAD })
        assertEquals(AnnouncementTexts.ARRIVED, all.last().text)
        assertEquals(1, all.count { it.kind == Kind.ARRIVAL })
    }

    @Test
    fun silentHintsAndPassedTurnsAreNotAnnounced() {
        val points = NavFixtures.line(1000.0 to 0.0, 0.0 to 500.0)
        val route = NavFixtures.route(points, listOf(hint(40, TurnCommand.OTHER), hint(100, TurnCommand.LEFT)))
        val navigator = Navigator(route)
        NavFixtures.walk(navigator, stepM = 5.0, toM = 300.0)
        // GPS-Lücke: der nächste Fix liegt schon hinter der Abbiegung → keine verspätete Ansage
        val after = NavFixtures.walk(navigator, stepM = 5.0, fromM = 1030.0, toM = 1100.0)
        val texts = after.flatMap { it.update.announcements }.map { it.text }
        assertTrue(texts.toString(), texts.none { "abbiegen" in it })
        assertNull(after.last().update.nextTurn)
    }

    @Test
    fun singleOutlierDoesNotSkipTurns() { // Review PR #22: Ausreißer am Rückweg einer Kehre
        // Kehre: 500 m Ost, links, 30 m Nord, links, 500 m West
        val points = NavFixtures.line(500.0 to 0.0, 0.0 to 30.0, -500.0 to 0.0)
        val route = NavFixtures.route(points, listOf(hint(50, TurnCommand.LEFT), hint(53, TurnCommand.LEFT)))
        val navigator = Navigator(route)
        NavFixtures.walk(navigator, stepM = 5.0, toM = 200.0)
        // ein Fix 45 m neben dem Hinweg, 15 m neben dem Rückweg
        val outlier = NavFixtures.offset(NavFixtures.origin, 200.0, 45.0)
        assertEquals(200.0, navigator.update(NavFix(outlier.lat, outlier.lon, 5.0)).progress.alongM, 1.0)
        val rest = NavFixtures.walk(navigator, stepM = 5.0, fromM = 205.0)
        assertEquals("Lage bleibt auf dem Hinweg", 205.0, rest.first().update.progress.alongM, 1.0)
        val now = rest.flatMap { it.update.announcements }.filter { it.kind == Kind.NOW }.map { it.hintIndex }
        assertEquals(listOf(0, 1), now)
        assertTrue(rest.last().update.arrived)
    }

    @Test
    fun arrivalNeedsATrustedFixOnTheRoute() { // Review PR #22: Fix weit weg oder ungenau nahe am Ziel
        val farBeyondEnd = NavFixtures.offset(NavFixtures.origin, 1000.0, 800.0) // 300 m hinter dem Ziel
        val first = Navigator(NavFixtures.lRoute()).update(NavFix(farBeyondEnd.lat, farBeyondEnd.lon, 5.0))
        assertFalse(first.arrived)
        assertTrue(first.announcements.none { it.kind == Kind.ARRIVAL })

        val navigator = Navigator(NavFixtures.lRoute())
        NavFixtures.walk(navigator, stepM = 5.0, toM = 1300.0)
        val vague = NavFixtures.offset(NavFixtures.origin, 1000.0, 515.0)
        val update = navigator.update(NavFix(vague.lat, vague.lon, accuracyM = 120.0))
        assertFalse(update.arrived)
    }

    @Test
    fun sentenceStartIsCapitalized() { // Review PR #22: „ein Kilometer“ am Satzanfang
        assertEquals("Navigation gestartet. Ein Kilometer bis zum Ziel.", AnnouncementTexts.start(1000.0))
        assertEquals("Track folgen. Ein Kilometer.", AnnouncementTexts.trackStart(1020.0))
    }

    @Test
    fun afterReroutingNoSecondStart() { // Review PR #22: nach jeder Abweichung wieder „Navigation gestartet“
        val first = Navigator(NavFixtures.lRoute(), rerouted = true).update(NavFix(50.0, 7.0, 5.0)).announcements
        assertEquals(listOf("Neue Route. 1,5 Kilometer bis zum Ziel."), first.map { it.text })
    }
}

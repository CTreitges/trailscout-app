package de.ctreitges.locuscraft.ui.area

import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.area.AreaData
import de.ctreitges.locuscraft.area.AreaQueueBench
import de.ctreitges.locuscraft.area.LoadFailure
import de.ctreitges.locuscraft.area.NetworkKind
import de.ctreitges.locuscraft.area.PartKind
import de.ctreitges.locuscraft.area.PhoneMaps
import de.ctreitges.locuscraft.area.QueuePhase
import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.map.MapPosition
import de.ctreitges.locuscraft.map.VisibleBox
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.theme.TrailScoutTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.pow

/**
 * Das ganze Blatt an der echten Schlange, nur die Downloads sind nachgestellt ([AreaQueueBench]): Jeder Tipp zählt nach dem,
 * was danach lädt oder nicht mehr lädt. Die Gegend braucht ein Höhengebiet ([HEIGHTS]) und ein Gebiet Offline-Routen ([ROUTES]).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AreaSheetUiTest {
    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    val disk = ReadingFolder()
    private val restoring = StateRestorationTester(rule)

    private val bench by lazy { AreaQueueBench(TestScope(), disk.newFolder("schlange")) }
    private val phone by lazy { disk.newFolder("handy") }

    /** Vom Planer als kaputt gemeldet, bis die Schlange das Gebiet neu geladen hat. */
    private var broken = emptySet<String>()
    private var view = MapPosition(GeoPoint(50.4, 6.5), 12.0)
    private var open by mutableStateOf(true)
    private val left = mutableListOf<String>()

    /** Hält jede Lesung an, solange er gesetzt und nicht freigegeben ist. */
    @Volatile private var held: HeldReading? = null

    private class HeldReading {
        val begun = CountDownLatch(1)
        val go = CountDownLatch(1)
    }

    private val finder = AreaFinder(
        { true }, { true }, { VisibleBox.of(view.center!!, 1080, 1900, view.bearing, 256 * 2.0.pow(view.zoom)) }, { view }, { view = it }, { null },
    )

    private fun source() = AreaSource(
        bench.queue, changes = flowOf(0),
        loads = combine(bench.elevation.owner, bench.routing.owner) { elevation, routing ->
            fun AreaQueueBench.FakeLoader.running(owner: DownloadOwner?) = RunningLoad(owner, name?.let { DownloadProgress(it, 45_000_000, 182_938_623) })
            mapOf(PartKind.ELEVATION to bench.elevation.running(elevation), PartKind.ROUTING to bench.routing.running(routing))
        },
        read = { region, unavailable ->
            held?.run {
                begun.countDown()
                go.await(10, TimeUnit.SECONDS)
            }
            val loaded = bench.files()
            loaded.forEach(::putOnPhone)
            AreaData.read(region, PhoneMaps.read(phone, phone, null), phone, phone, broken - loaded.toSet(), unavailable, System.currentTimeMillis())
        },
        io = disk.io,
        online = bench.network.changes.map { it != NetworkKind.NONE },
    )

    private fun putOnPhone(name: String) {
        if (name.startsWith("N")) RandomAccessFile(DemTile.file(phone, name), "rw").use { it.setLength(DemTile.HGT_BYTES) } else File(phone, "$name.rd5").writeText("Routen")
    }

    /** Liegt schon auf dem Handy, für das Blatt und für die Schlange. */
    private fun alreadyHere(name: String) = File(bench.disk, name).writeText("da")

    private fun showSheet() {
        val actions = AreaActions({ left += "Karte holen" }, { left += "zeigen" }, { left += "Browser" }, { left += "Karten ansehen" })
        restoring.setContent { TrailScoutTheme { if (open) AreaMenuSheet(finder, { source() }, actions, onClose = { open = false }) } }
    }

    private fun count(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size

    /** Gelesen wird nebenher: warten, bis [text] dasteht. */
    private fun awaitText(text: String) = rule.waitUntil("„$text“ fehlt", 10_000) { count(text) > 0 }

    /** Wartet, bis die Zeile für TalkBack genau so klingt. */
    private fun awaitRow(spoken: String) = rule.waitUntil("„$spoken“ fehlt", 10_000) { rule.onAllNodesWithContentDescription(spoken).fetchSemanticsNodes().isNotEmpty() }

    /** Ein neuer Stand macht das Blatt höher oder niedriger. Käme er während eines Tipps, rückte der Knopf unter dem Finger weg. */
    private fun settle() = disk.settle {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun tap(text: String) {
        awaitText(text)
        settle()
        rule.onNodeWithText(text).performClick()
        rule.waitForIdle()
    }

    /** Der Knopf einer Zeile heißt für TalkBack mit der Datenart, so ist er eindeutig. */
    private fun tapInRow(spoken: String) {
        awaitRow(spoken)
        settle()
        rule.onNodeWithContentDescription(spoken).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun finish() {
        rule.runOnIdle { bench.finish() }
        rule.waitForIdle()
    }

    @Test
    fun loadInARowLoadsExactlyThisRow() {
        showSheet()
        tapInRow("Offline-Routen laden")
        assertEquals(listOf(ROUTES), bench.started)
        awaitRow("Offline-Routen, lädt")
        assertEquals("die andere Zeile behält ihren Knopf", 1, rule.onAllNodesWithContentDescription("Höhendaten laden").fetchSemanticsNodes().size)
        tapInRow("Höhendaten laden")
        awaitRow("Höhendaten, kommt gleich dran")
        finish()
        assertEquals(listOf(ROUTES, HEIGHTS), bench.started)
        finish()
        awaitText("Routen und Höhen sind da. Die Karte fehlt noch. Tippe bei „Karte“ auf „Karte holen“.")
        assertEquals(listOf(ROUTES, HEIGHTS), bench.files())
        assertEquals("nichts mehr zu laden", 0, count("Laden") + count("Abbrechen"))
    }

    @Test
    fun loadEverythingTakesOnlyWhatIsMissing() {
        alreadyHere(HEIGHTS)
        showSheet()
        tap("Offline-Routen laden · etwa 183 MB")
        assertEquals(listOf(ROUTES), bench.started)
    }

    @Test
    fun loadEverythingLoadsPartAfterPartAndCancelKeepsWhatIsFinished() {
        showSheet()
        tap(BOTH)
        assertEquals(listOf(HEIGHTS), bench.started)
        finish()
        assertEquals(listOf(HEIGHTS, ROUTES), bench.started)
        awaitRow("Höhendaten, ist da")
        tap("Abbrechen")
        assertEquals("nichts lädt mehr", null, bench.loading)
        assertEquals(QueuePhase.IDLE, bench.phase)
        assertEquals("Fertiges bleibt, Halbes ist weg", listOf(HEIGHTS), bench.files())
        awaitText("Offline-Routen laden · etwa 183 MB")
        assertEquals(0, count("Abbrechen"))
    }

    @Test
    fun reloadReplacesABrokenPart() {
        alreadyHere(HEIGHTS)
        putOnPhone(ROUTES)
        broken = setOf(ROUTES)
        showSheet()
        tapInRow("Offline-Routen neu laden")
        assertEquals(listOf(ROUTES), bench.started)
        finish()
        awaitRow("Offline-Routen, ist da")
    }

    @Test
    fun onceMoreAfterAnErrorLoadsEverythingThatIsStillOpen() {
        showSheet()
        tap(BOTH)
        rule.runOnIdle { bench.fail(LoadFailure.ServerError) }
        tap("Noch einmal")
        assertEquals(listOf(HEIGHTS, HEIGHTS), bench.started)
        finish()
        assertEquals("auch die Offline-Routen kommen noch", listOf(HEIGHTS, HEIGHTS, ROUTES), bench.started)
    }

    @Test
    fun withoutWifiTheQueueWaitsAndLoadAnywayGoesOnAtOnce() {
        showSheet()
        tap(BOTH)
        rule.runOnIdle { bench.network.kind = NetworkKind.METERED }
        awaitRow("Offline-Routen, wartet auf WLAN")
        assertEquals("nichts lädt von selbst mobil", null, bench.loading)
        assertEquals("ein Knopf für alles", 1, count("Trotzdem laden"))
        tap("Trotzdem laden")
        assertEquals(HEIGHTS, bench.loading)
        finish()
        assertEquals("der Tipp galt für alles", ROUTES, bench.loading)
    }

    @Test
    fun withoutAnyNetTheQueueWaitsAndOnlyCancelIsLeft() {
        bench.network.kind = NetworkKind.METERED
        alreadyHere(ROUTES)
        showSheet()
        tapInRow("Höhendaten laden") // klein genug, mobil ohne Rückfrage
        assertEquals(HEIGHTS, bench.loading)
        rule.runOnIdle { bench.network.kind = NetworkKind.NONE }
        awaitRow("Höhendaten, wartet auf Internet")
        assertEquals("hier hilft kein Tipp", 0, count("Trotzdem laden") + count("Laden") + count("Noch einmal"))
        tap("Abbrechen")
        assertEquals(QueuePhase.IDLE, bench.phase)
        assertEquals(null, bench.loading)
    }

    @Test
    fun aDownloadOfSomebodyElseShowsItsProgressButCannotBeCancelledHere() {
        alreadyHere(HEIGHTS)
        bench.routing.begin(ROUTES, DownloadOwner.PLANNER)
        showSheet()
        awaitText("Lädt schon für die Route.")
        awaitRow("Offline-Routen, lädt. Lädt schon für die Route")
        assertEquals("nur wer es gestartet hat, bricht es ab", 0, count("Abbrechen") + count("Laden"))
        rule.runOnIdle { bench.routing.finish() }
        awaitRow("Offline-Routen, ist da")
    }

    @Test
    fun onMobileDataNothingLoadsBeforeTheAnswer() {
        bench.network.kind = NetworkKind.METERED
        showSheet()
        tap(BOTH)
        awaitText("Du bist nicht im WLAN.")
        assertEquals(1, count("Das Laden kann Geld kosten."))
        tap("Jetzt nicht")
        assertEquals(0, count("Das Laden kann Geld kosten."))
        tap(BOTH)
        rule.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals("Zurück heißt auch „Jetzt nicht“", 0, count("Das Laden kann Geld kosten."))
        assertEquals(emptyList<String>(), bench.started)
        assertTrue("das Blatt steht noch", open)

        tapInRow("Offline-Routen laden")
        tap("Trotzdem laden")
        assertEquals("genau die angetippte Zeile, ohne zweite Frage", listOf(ROUTES), bench.started)
        assertEquals(0, count("Das Laden kann Geld kosten."))
    }

    @Test
    fun turningThePhoneKeepsTheQuestionAndWhatWasTapped() {
        bench.network.kind = NetworkKind.METERED
        showSheet()
        tapInRow("Offline-Routen laden")
        awaitText("Das Laden kann Geld kosten.")
        restoring.emulateSavedInstanceStateRestore()
        tap("Trotzdem laden")
        assertEquals(listOf(ROUTES), bench.started)

        rule.runOnIdle { bench.fail(LoadFailure.ServerError) }
        tap("Noch einmal")
        awaitText("Das Laden kann Geld kosten.")
        restoring.emulateSavedInstanceStateRestore()
        tap("Trotzdem laden")
        assertEquals("auch „Noch einmal“ bleibt gemerkt", listOf(ROUTES, ROUTES), bench.started)
    }

    @Test
    fun tooLittleSpaceNamesBothNumbersAndLeadsToTheMaps() {
        bench.free = 209_900_000
        showSheet()
        tap(BOTH)
        awaitText("Zu wenig Platz")
        assertEquals("nötig aufgerundet, frei abgerundet", 1, count("409 MB nötig, 209 MB frei. Lösche eine alte Karte oder Fotos."))
        restoring.emulateSavedInstanceStateRestore()
        awaitText("409 MB nötig, 209 MB frei. Lösche eine alte Karte oder Fotos.")
        tap("Karten ansehen")
        assertEquals(listOf("Karten ansehen"), left)
        assertEquals("vor dem ersten Byte", emptyList<String>(), bench.started)
        assertEquals(0, count("Zu wenig Platz"))
        bench.free = 500_000_000
        tap(BOTH)
        assertEquals("nach dem Löschen geht es", listOf(HEIGHTS), bench.started)
    }

    @Test
    fun withoutInternetTheSheetSaysSoAndTheLoadButtonsRest() {
        bench.network.kind = NetworkKind.NONE
        showSheet()
        awaitText(NO_INTERNET)
        listOf("Offline-Routen laden", "Höhendaten laden").forEach { rule.onNodeWithContentDescription(it).assertIsNotEnabled() }
        rule.onNodeWithText(BOTH).assertIsNotEnabled()
        rule.onNodeWithText("Karte holen").assertIsEnabled()
        rule.runOnIdle { bench.network.kind = NetworkKind.UNMETERED }
        rule.waitForIdle()
        assertEquals(0, count(NO_INTERNET))
        tap(BOTH)
        assertEquals(listOf(HEIGHTS), bench.started)
    }

    @Test
    fun withNothingToLoadTheSheetDoesNotMentionTheInternet() {
        listOf(HEIGHTS, ROUTES).forEach(::alreadyHere)
        bench.network.kind = NetworkKind.NONE
        showSheet()
        awaitRow("Offline-Routen, ist da")
        assertEquals(0, count(NO_INTERNET))
    }

    @Test
    fun aTapThatFailsDespiteTheNetSaysWhyAndMayBeRepeated() {
        bench.network.answer = NetworkKind.NONE
        showSheet()
        tap(BOTH)
        awaitText(NO_INTERNET)
        assertEquals(emptyList<String>(), bench.started)
        bench.network.answer = null
        tap(BOTH)
        assertEquals("der Knopf war nicht aus", listOf(HEIGHTS), bench.started)
        assertEquals(0, count(NO_INTERNET))
    }

    /** Die Ansicht des Blatts; sie trägt den Schalter „Bildschirm bleibt an“. */
    private fun screenStaysOn() = (rule.onNodeWithText("Daten für diese Gegend").fetchSemanticsNode().root as ViewRootForTest).view.keepScreenOn

    @Test
    fun theScreenStaysOnOnlyWhileTheOpenSheetIsLoading() {
        showSheet()
        awaitText(BOTH)
        assertFalse(screenStaysOn())
        assertEquals(0, count(KEEP_OPEN))
        tap(BOTH)
        awaitText(KEEP_OPEN)
        assertTrue(screenStaysOn())
        rule.runOnIdle { bench.network.kind = NetworkKind.METERED }
        awaitRow("Offline-Routen, wartet auf WLAN")
        assertFalse("beim Warten auf WLAN bliebe er die ganze Nacht an", screenStaysOn())
        assertEquals(0, count(KEEP_OPEN))
        rule.runOnIdle { bench.network.kind = NetworkKind.UNMETERED }
        awaitText(KEEP_OPEN)
        assertTrue(screenStaysOn())
        finish()
        finish()
        rule.waitUntil(10_000) { count(KEEP_OPEN) == 0 }
        assertFalse("fertig", screenStaysOn())
    }

    @Test
    fun closingTheSheetKeepsLoadingAndShowsTheProgressAgain() {
        showSheet()
        tap(BOTH)
        tap("Schließen")
        assertFalse("der Tipp auf „Schließen“ ging ins Leere", open)
        assertEquals("Schließen bricht nichts ab", HEIGHTS, bench.loading)
        open = true
        awaitRow("Höhendaten, lädt")
        assertEquals(1, count("Abbrechen"))
    }

    @Test
    fun closingDuringAReadingDisturbsNothing() {
        showSheet()
        awaitText(BOTH)
        settle()
        val reading = HeldReading().also { held = it }
        tap(BOTH)
        assertTrue("der Tipp löst eine Lesung aus", reading.begun.await(10, TimeUnit.SECONDS))
        rule.onNodeWithText("Schließen").performClick()
        assertFalse(open)
        rule.waitForIdle()
        held = null
        reading.go.countDown()
        settle() // die Lesung ist zu Ende, ihr Blatt ist weg
        assertEquals("es lädt weiter", HEIGHTS, bench.loading)
        open = true
        awaitRow("Höhendaten, lädt")
    }

    private companion object {
        const val NO_INTERNET = "Kein Internet. Geh ins WLAN, dann kannst du laden."
        const val KEEP_OPEN = "Lass die App offen, bis alles geladen ist. Der Bildschirm bleibt dabei an. Schließt du dieses Blatt, geht er wieder von allein aus."
        const val HEIGHTS = "N50E006"
        const val ROUTES = "E5_N50"
        const val BOTH = "Routen und Höhen laden · etwa 193 MB"
    }
}

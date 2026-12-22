package de.ctreitges.locuscraft.ui

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationBanner
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.location.LocationStatus
import de.ctreitges.locuscraft.location.PointHere
import de.ctreitges.locuscraft.map.MapEngine
import de.ctreitges.locuscraft.recording.RecordingGap
import de.ctreitges.locuscraft.ui.components.TsMessageBar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/**
 * Drehen mit einer echten neuen Activity (Prüfer TF-SHELL2, R4): „Rückgängig“ und Fehler stehen danach wieder da und
 * wirken, Geschlossenes kommt nicht wieder. Alles, was MainActivity beim Aufbau tut, macht hier [start].
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class RotatedMessagesTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val lib = MemoryLibraryDao()
    private var conditions by mutableStateOf(NoticeConditions())
    private var locationOn by mutableStateOf(true)
    private lateinit var library: LibraryController
    private val messages get() = KeptMessages.of(rule.activity).messages
    private var opened = 0
    private var saidM: Float? = null

    private fun start(map: Boolean = true) {
        rule.runOnUiThread {
            val kept = KeptMessages.of(rule.activity)
            val messages = kept.messages
            library = LibraryController(
                rule.activity, CoroutineScope(Dispatchers.Unconfined), lib, quickUndo = kept.quickUndo, onUndoable = messages::say,
            ) { messages.say(it) }
            val focused = object : WindowInfo {
                override val isWindowFocused = true
            }
            rule.activity.setContent {
                CompositionLocalProvider(LocalWindowInfo provides focused) {
                    val place = rememberMessagePlace()
                    if (map) {
                        val conditions = conditions
                        LaunchedEffect(locationOn) { messages.onLocationChanged(conditions.follow, FixState.NONE, LocationAccess.PRECISE, locationOn) }
                        val effects = NoticeEffects(undo = library::undo, forgetUndo = library::forgetUndo, openLocationSettings = { opened++ }, savePointAnyway = { saidM = it })
                        val notice = messages.shown(conditions)
                        MessageTouch(notice, place, uncovered = true) {}
                        TsMessageBar(
                            notice?.message,
                            onDismiss = { notice?.let { messages.close(it, conditions, effects) } },
                            onAction = { notice?.let { messages.act(it, conditions, effects) } },
                            onTimeout = { notice?.let(messages::expire) },
                            modifier = Modifier.messagePlace(place),
                        )
                    } else {
                        val recent = messages.recent()
                        MessageTouch(recent, place, uncovered = true) {}
                        val actions = library.actions({}, {}, onUndo = { messages.undo(recent, library::undo) })
                        LibraryScreen(emptyList(), emptyMap(), recent?.text, actions, Modifier.messagePlace(place), ui = library.ui, undo = recent?.undo)
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun rotate(map: Boolean = true) {
        val before = rule.activity
        rule.activityRule.scenario.recreate()
        check(rule.activity !== before) { "keine neue Activity" }
        start(map)
    }

    private fun pass(millis: Long) {
        rule.mainClock.advanceTimeBy(millis)
        rule.waitForIdle()
    }

    private fun tap(label: String) {
        pass(1_100)
        rule.onNodeWithText(label).performClick()
        rule.waitForIdle()
    }

    private fun points() = runBlocking { lib.allPoints() }.size
    private fun text(id: Int, vararg values: Any) = rule.activity.getString(id, *values)
    private fun assertGone(text: String) = rule.onNodeWithText(text).assertDoesNotExist()

    private fun undoWorksAfterRotating(map: Boolean) {
        start(map)
        rule.runOnUiThread { library.quickPoints.add(50.3, 6.9) }
        rule.waitForIdle()
        assertEquals(1, points())
        rotate(map)
        rule.onNodeWithText("Rückgängig").assertIsDisplayed()
        tap("Rückgängig")
        assertEquals("„Rückgängig“ entfernt den Punkt", 0, points())
    }

    @Test fun undoOfAQuickPointWorksAfterRotatingOnTheMap() = undoWorksAfterRotating(map = true)
    @Test fun undoOfAQuickPointWorksAfterRotatingInTheLibrary() = undoWorksAfterRotating(map = false)

    /** „Schließen“ beendet „Rückgängig“ endgültig; der Punkt bleibt. */
    @Test
    fun closedUndoStaysClosedAndThePointStays() {
        start()
        rule.runOnUiThread { library.quickPoints.add(50.3, 6.9) }
        rule.waitForIdle()
        tap("Schließen")
        rotate()
        assertGone("Rückgängig")
        assertEquals(1, points())
    }

    @Test
    fun anErrorStaysUntilClosed() {
        val error = text(R.string.share_failed)
        start()
        rule.runOnUiThread { messages.say(error) }
        rotate()
        rule.onNodeWithText(error).assertIsDisplayed()
        pass(30_000)
        rule.onNodeWithText(error).assertIsDisplayed()
        tap("Schließen")
        rotate()
        assertGone(error)
    }

    /** Der Knopf kommt mit, und die Meldung endet weiter von selbst, sobald ihr Grund weg ist. */
    @Test
    fun theButtonAndTheReasonOfAMessageComeAlong() {
        val off = text(R.string.fix2_point_location_off)
        locationOn = false
        start()
        rule.runOnUiThread { messages.sayPointHere(PointHere.SWITCHED_OFF) }
        rotate()
        rule.onNodeWithText(off).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.rec_action_location_on)).assertIsDisplayed()
        rule.runOnUiThread { locationOn = true }
        rule.waitForIdle()
        assertGone(off)
    }

    /** „Trotzdem speichern“ gilt auch nach dem Drehen nur für die Genauigkeit, die in der Meldung steht. */
    @Test
    fun theNamedAccuracyComesAlong() {
        start()
        rule.runOnUiThread { messages.sayPointHere(PointHere.TOO_INEXACT, 80f) }
        rotate()
        rule.onNodeWithText(text(R.string.fix4_point_inexact, "± 80 m")).assertIsDisplayed()
        tap("Trotzdem speichern")
        assertEquals(80f, saidM)
    }

    @Test
    fun aClosedGapIsNotReportedAgain() {
        conditions = NoticeConditions(gap = RecordingGap(1_000, 600_000))
        start()
        tap("Schließen")
        assertGone("Schließen")
        rotate()
        assertGone("Schließen")
    }

    /** Direkt nach dem Drehen sind Aufzeichnung und Folgen noch nicht bekannt; der geschlossene Hinweis bleibt trotzdem weg. */
    @Test
    fun aClosedSearchHintStaysAwayWhileTheScreenIsRebuilt() {
        val searching = NoticeConditions(status = LocationStatus.SEARCHING, follow = FollowState.SEARCHING, running = true)
        conditions = searching
        start()
        tap("Schließen")
        assertGone("Suche GPS-Signal …")
        rule.runOnUiThread { conditions = searching.copy(follow = FollowState.OFF) }
        rotate()
        rule.runOnUiThread { conditions = searching }
        rule.waitForIdle()
        assertGone("Suche GPS-Signal …")
    }

    /** In der Bibliothek steht jedes Ereignis nur eine Weile; Drehen holt es nicht zurück. */
    @Test
    fun aMessageThatWasOverInTheLibraryStaysAway() {
        val error = text(R.string.share_failed)
        start(map = false)
        rule.runOnUiThread { messages.say(error) }
        rule.waitForIdle()
        rule.onNodeWithText(error).assertIsDisplayed()
        pass(10_100)
        assertGone(error)
        rotate(map = false)
        assertGone(error)
    }

    /** „Standort abgelehnt“ geschlossen: Der Hinweis hängt am Standort, nicht an den Meldungen. */
    @Test
    fun aClosedLocationHintStaysClosed() {
        rule.runOnUiThread {
            shadowOf(rule.activity.application).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            val before = LocationController(rule.activity, stub<MapEngine>(), null) { null }
            before.onDenied()
            assertEquals(LocationBanner.DENIED, before.banner)
            before.bannerDismissed = true
            val saved = Bundle().also(before::saveState)
            assertEquals(LocationBanner.NONE, LocationController(rule.activity, stub<MapEngine>(), saved) { null }.banner)
        }
    }

    private inline fun <reified T> stub(): T = stub(T::class.java) as T

    /** Attrappe für Schnittstellen, deren Antworten hier egal sind (wie in GuidanceRotationTest). */
    private fun stub(type: Class<*>): Any = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
        val result = method.returnType
        when {
            result == Boolean::class.javaPrimitiveType -> false
            result.isInterface && result.name.startsWith("de.ctreitges") -> stub(result)
            else -> null
        }
    }
}

package de.ctreitges.locuscraft.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.location.MapLocation
import de.ctreitges.locuscraft.map.MapEngine
import de.ctreitges.locuscraft.map.MapRotation
import de.ctreitges.locuscraft.map.NeedleState
import de.ctreitges.locuscraft.map.RotationMode
import de.ctreitges.locuscraft.ui.components.assertFullyReadable
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.ui.theme.TrailScoutTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.lang.reflect.Proxy

/**
 * Kompassnadel (F12): Tippen öffnet das Blatt „Kartendrehung“, das Zeichen nennt den geltenden Modus, „N“ wächst nicht
 * mit. Echt sind [LocationController], Nadel und Blatt; nur der Kartenmotor ist nachgestellt ([Engine]).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RotationControlsUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var bearing by mutableFloatStateOf(0f)
    private var asked = 0

    /** Kartenmotor nach dem Vertrag von [MapLocation.setRotation]: Mitdrehen schaltet das Folgen ein, „Norden oben“ dreht auf 0°. */
    private class Engine(private val app: Application) {
        var rotationChanged: (RotationMode) -> Unit = {}
        var followingChanged: (Boolean) -> Unit = {}
        var turn: (Float) -> Unit = {}
        var mode = RotationMode.NORTH_UP
        var enabled = false

        fun setRotation(to: RotationMode) {
            mode = to
            rotationChanged(to)
            if (enabled && MapRotation.isAuto(to)) followingChanged(true)
            MapRotation.bearingOnSwitch(to)?.let { turn(it.toFloat()) }
        }

        /** Zwei-Finger-Drehung. */
        fun turnByHand(degrees: Float) {
            mode = MapRotation.onRotateGesture()
            rotationChanged(mode)
            turn(degrees)
        }

        private inline fun <reified T> fake(crossinline answer: (String, Array<Any?>) -> Any?): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
                val result = answer(method.name, args ?: emptyArray())
                if (method.returnType == Boolean::class.javaPrimitiveType) result as? Boolean ?: false else result.takeUnless { it == Unit }
            } as T

        @Suppress("UNCHECKED_CAST")
        private val location = fake<MapLocation> { name, args ->
            when (name) {
                "connect" -> {
                    mode = args[0] as RotationMode
                    rotationChanged = args[1] as (RotationMode) -> Unit
                    followingChanged = args[2] as (Boolean) -> Unit
                }
                "setRotation" -> setRotation(args[0] as RotationMode)
                "getRotation" -> mode
                "setEnabled" -> enabled = args[0] as Boolean
                "isAttached" -> true
                else -> null
            }
        }

        @Suppress("UNCHECKED_CAST")
        val map = fake<MapEngine> { name, args ->
            when (name) {
                "getView" -> View(app)
                "getLocation" -> location
                "onBearingChanged" -> turn = args[0] as (Float) -> Unit
                else -> null
            }
        }
    }

    private var engine = Engine(app)
    private lateinit var location: LocationController

    private fun allow(vararg permissions: String) = shadowOf(app).grantPermissions(*permissions)
    private fun allowPrecise() = allow(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    /** Neuer Start der App oder, mit [saved], Neuaufbau nach dem Drehen des Geräts. */
    private fun start(saved: Bundle? = null) {
        engine = Engine(app)
        location = LocationController(Robolectric.buildActivity(ComponentActivity::class.java).create().get(), engine.map, saved) { null }
    }

    /** Verdrahtet wie in `MainScreen` ([mainScreenOpensTheSheet]). */
    @Composable
    private fun Stage() {
        var open by rememberSaveable { mutableStateOf(false) }
        CompassNeedle(location.needle, { location.mapBearing }, onClick = { open = true })
        if (open) RotationSheet(location, requestLocation = { asked++ }, onDismiss = { open = false })
    }

    private fun show(needle: NeedleState, fontScale: Float = 1f) =
        rule.show(fontScale) { CompassNeedle(needle, bearing = { bearing }, onClick = {}) }

    private fun stateIs(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)
    private fun assertSays(text: String) = rule.onNodeWithTag(NEEDLE_TAG).assert(stateIs(text))
    private fun assertDraws(name: String) = rule.onNodeWithTag(name, useUnmergedTree = true).assertExists("Nadel zeichnet nicht $name")
    private fun tapNeedle() = rule.onNodeWithTag(NEEDLE_TAG).performClick()
    private fun pick(option: String) = rule.onNodeWithText(option).performClick()

    private fun assertMarked(marked: String?) {
        rule.onAllNodes(isSelectable()).assertCountEquals(OPTIONS.size)
        OPTIONS.forEach { rule.onNodeWithText(it).run { if (it == marked) assertIsSelected() else assertIsNotSelected() } }
    }

    private fun assertSheetClosed() = rule.onAllNodesWithText("Kartendrehung").assertCountEquals(0)

    @Test
    fun needleOpensTheSheetWithTheCurrentModeMarked() {
        allowPrecise()
        start()
        rule.show(1f) { Stage() }
        assertSheetClosed()
        tapNeedle()
        rule.onNodeWithText("Kartendrehung").assertIsDisplayed()
        assertMarked("Norden oben")
    }

    @Test
    fun everyChoiceSwitchesTheModeAndTheDrawing() {
        allowPrecise()
        start()
        rule.show(1f) { Stage() }
        assertDraws("needle_NORTH_UP")
        assertSays("Norden oben")
        listOf(
            Triple("Gehrichtung oben", RotationMode.COURSE_UP, "Gehrichtung oben. Norden ist oben"),
            Triple("Blickrichtung oben", RotationMode.COMPASS, "Blickrichtung oben. Norden ist oben"),
            Triple("Norden oben", RotationMode.NORTH_UP, "Norden oben"),
        ).forEach { (option, mode, spoken) ->
            tapNeedle()
            pick(option)
            assertSheetClosed()
            assertEquals(mode, engine.mode)
            assertDraws("needle_$mode")
            assertSays(spoken)
            tapNeedle()
            assertMarked(option)
            pick(option)
        }
        assertEquals("Standort ist erlaubt: keine Frage", 0, asked)
    }

    /** Das Menü stellt über denselben [LocationController] um; die Nadel zieht mit, ohne angetippt zu werden. */
    @Test
    fun choiceFromTheMenuChangesTheNeedle() {
        allowPrecise()
        start()
        var menu by mutableStateOf(true)
        rule.show(1f) {
            CompassNeedle(location.needle, { location.mapBearing }, onClick = {})
            if (menu) RotationSheet(location, requestLocation = {}, onDismiss = { menu = false })
        }
        pick("Blickrichtung oben")
        assertDraws("needle_COMPASS")
    }

    @Test
    fun northUpChosenAgainAlignsTheMap() {
        allowPrecise()
        start()
        rule.show(1f) { Stage() }
        rule.runOnIdle { engine.turn(40f) }
        assertSays("Norden oben. Karte um 40 Grad gedreht")
        tapNeedle()
        assertMarked("Norden oben")
        pick("Norden oben")
        assertSays("Norden oben")
        assertEquals(0f, location.mapBearing, 0f)
    }

    @Test
    fun turningByHandClaimsNoModeUntilOneIsChosen() {
        allowPrecise()
        start()
        rule.show(1f) { Stage() }
        rule.runOnIdle { engine.turnByHand(90f) }
        assertDraws("needle_FREE")
        assertSays("Von Hand gedreht. Karte um 90 Grad gedreht")
        tapNeedle()
        assertMarked(null)
        pick("Gehrichtung oben")
        assertDraws("needle_COURSE_UP")
        rule.runOnIdle { engine.turnByHand(120f) }
        assertDraws("needle_FREE")
        tapNeedle()
        pick("Norden oben")
        assertDraws("needle_NORTH_UP")
        assertSays("Norden oben")
    }

    @Test
    fun withoutFollowingTheChosenModeRests() {
        allowPrecise()
        start()
        rule.show(1f) { Stage() }
        tapNeedle()
        pick("Gehrichtung oben")
        rule.runOnIdle { engine.followingChanged(false) } // Karte verschoben
        assertDraws("needle_COURSE_UP_resting")
        assertSays("Gehrichtung oben, wartet, bis die Karte dir folgt. Norden ist oben")
        tapNeedle()
        assertMarked("Gehrichtung oben")
    }

    /** Nur „ungefähr“ erlaubt: Es gibt keinen GPS-Kurs, die Karte dreht mit dem Kompass. */
    @Test
    fun courseWithoutGpsShowsTheCompassDrawing() {
        allow(Manifest.permission.ACCESS_COARSE_LOCATION)
        start()
        rule.show(1f) { Stage() }
        tapNeedle()
        pick("Gehrichtung oben")
        assertDraws("needle_COMPASS")
        assertSays("Gehrichtung oben, ohne GPS nach deiner Blickrichtung. Norden ist oben")
        tapNeedle()
        assertMarked("Gehrichtung oben")
    }

    /** Nur „ungefähr“ erlaubt und „Gehrichtung oben“ gewählt: Die Karte dreht ersatzweise mit dem Kompass. */
    private fun startWithoutCourse(fontScale: Float = 1f) {
        allow(Manifest.permission.ACCESS_COARSE_LOCATION)
        start()
        rule.show(fontScale) { Stage() }
        tapNeedle()
        pick("Gehrichtung oben")
    }

    private fun assertNoHint() = rule.onAllNodesWithText(HINT, useUnmergedTree = true).assertCountEquals(0)

    /** Der Hinweis gehört zur Option, Vorleser lesen ihn mit. Er geht bei offenem Blatt, sobald es den GPS-Kurs gibt. */
    @Test
    fun hintAtCourseUpWhileTheCompassTurnsTheMap() {
        startWithoutCourse()
        tapNeedle()
        assertMarked("Gehrichtung oben")
        rule.onNodeWithText("Gehrichtung oben").assert(hasText(HINT)).assertIsDisplayed()
        rule.onAllNodesWithText(HINT).assertCountEquals(1)
        allowPrecise()
        rule.runOnIdle { location.refreshAccess() }
        assertNoHint()
        assertMarked("Gehrichtung oben")
        assertDraws("needle_COURSE_UP")
    }

    @Test
    fun noHintWhenCourseUpIsNotReplacedByTheCompass() {
        startWithoutCourse()
        rule.runOnIdle { engine.followingChanged(false) } // Karte verschoben: Sie dreht gar nicht.
        tapNeedle()
        assertNoHint()
        listOf("Norden oben", "Blickrichtung oben").forEach {
            pick(it)
            tapNeedle()
            assertMarked(it)
            assertNoHint()
        }
        rule.runOnIdle { engine.turnByHand(90f) }
        assertMarked(null)
        assertNoHint()
    }

    private fun assertHintReadable() {
        startWithoutCourse(fontScale = 2f)
        OPTIONS.forEach { option ->
            tapNeedle()
            if (location.rotation == RotationMode.COURSE_UP) {
                val hint = rule.onNodeWithText(HINT, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
                hint.assertFullyReadable()
                val node = hint.fetchSemanticsNode()
                assertEquals("Hinweis ganz im Bild", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
            }
            rule.onNodeWithText(option).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            pick(option)
            assertEquals(option, OPTIONS[location.rotation.ordinal])
        }
    }

    @Test
    fun hintIsReadableAtLargeFont() = assertHintReadable()

    @Test
    @Config(qualifiers = "w914dp-h411dp-land")
    fun hintIsReadableInLandscapeAtLargeFont() = assertHintReadable()

    @Test
    fun missingPermissionIsAskedForTurningModesOnly() {
        start()
        rule.show(1f) { Stage() }
        tapNeedle()
        pick("Norden oben")
        assertEquals(0, asked)
        tapNeedle()
        pick("Gehrichtung oben")
        assertEquals(1, asked)
        tapNeedle()
        pick("Blickrichtung oben")
        assertEquals(2, asked)
    }

    @Test
    fun backClosesTheSheetOnly() {
        allowPrecise()
        start()
        rule.show(1f) { Stage() }
        tapNeedle()
        rule.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        assertSheetClosed()
        assertDraws("needle_NORTH_UP")
    }

    @Test
    fun openSheetSurvivesTurningTheDevice() {
        allowPrecise()
        start()
        val tester = StateRestorationTester(rule)
        tester.setContent { TrailScoutTheme { Stage() } }
        tapNeedle()
        tester.emulateSavedInstanceStateRestore()
        assertMarked("Norden oben")
    }

    /** Drehen des Geräts behält auch „von Hand gedreht“; ein Neustart nimmt den gespeicherten Modus (`rotation_mode`). */
    @Test
    fun modeSurvivesTurningTheDeviceAndRestart() {
        allowPrecise()
        // So hat es jede ältere Fassung der App gespeichert.
        app.getSharedPreferences("location", Context.MODE_PRIVATE).edit().putString("rotation_mode", "COMPASS").commit()
        start()
        assertEquals(RotationMode.COMPASS, location.needle.chosen)
        location.chooseRotation(RotationMode.COURSE_UP)
        assertEquals(NeedleState(RotationMode.COURSE_UP), location.needle)
        engine.turnByHand(30f)
        val saved = Bundle().also(location::saveState)
        start(saved)
        assertEquals(NeedleState(RotationMode.FREE), location.needle)
        start()
        assertEquals(RotationMode.COURSE_UP, location.needle.chosen)
    }

    private fun assertSheetUsable(fontScale: Float) {
        allowPrecise()
        start()
        rule.show(fontScale) { Stage() }
        OPTIONS.forEach { option ->
            tapNeedle()
            rule.onNodeWithText(option).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            rule.onNodeWithText(option, useUnmergedTree = true).assertFullyReadable()
            pick(option)
            assertEquals(option, OPTIONS[location.rotation.ordinal])
        }
    }

    @Test
    fun sheetIsUsableAtLargeFont() = assertSheetUsable(2f)

    @Test
    @Config(qualifiers = "w914dp-h411dp-land")
    fun sheetIsUsableInLandscapeAtLargeFont() = assertSheetUsable(2f)

    /** Die Zeichnungen unterscheiden sich in der Form: einfarbig gezeichnet, je zwei haben deutlich andere Pixel. */
    @Test
    fun drawingsDifferInShapeNotOnlyInColor() {
        val drawn = (RotationMode.entries.map { NeedleState(it) } + listOf(RotationMode.COURSE_UP, RotationMode.COMPASS).map { NeedleState(it, resting = true) })
            .associateWith { needle ->
                val image = ImageBitmap(112, 112)
                CanvasDrawScope().draw(Density(2f), LayoutDirection.Ltr, Canvas(image), Size(112f, 112f)) {
                    drawNeedleSign(needle, Color.Black, Color.Black, Color.Black)
                }
                val pixels = image.toPixelMap()
                BooleanArray(112 * 112) { pixels[it % 112, it / 112].alpha > 0.5f }
            }
        val names = drawn.keys.toList()
        for (i in names.indices) {
            assertTrue("${names[i]} ist leer", drawn.getValue(names[i]).count { it } > 100)
            for (j in i + 1 until names.size) {
                val a = drawn.getValue(names[i])
                val b = drawn.getValue(names[j])
                val different = a.indices.count { a[it] != b[it] }
                val all = a.indices.count { a[it] || b[it] }
                assertTrue("${names[i]} und ${names[j]}: nur $different von $all Pixeln verschieden", different * 4 >= all)
            }
        }
    }

    /** M8: Das „N“ lag bei 200 % Schrift über der Spitze; es bleibt 13 dp groß, bei „Norden oben“ 24 dp. */
    @Test
    fun letterStaysTheSameSizeAtLargeFont() {
        var needle by mutableStateOf(NeedleState(RotationMode.FREE))
        rule.show(2f) { CompassNeedle(needle, bearing = { bearing }, onClick = {}) }
        fun letter(): Float {
            val results = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText("N", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            val input = results.single().layoutInput
            return with(input.density) { input.style.fontSize.toDp().value }
        }
        assertEquals(13f, letter(), 0.5f)
        needle = NeedleState(RotationMode.NORTH_UP)
        assertEquals(24f, letter(), 0.5f)
        rule.onNodeWithTag(NEEDLE_TAG).assertWidthIsEqualTo(56.dp).assertHeightIsEqualTo(56.dp)
    }

    @Test
    fun needleTellsScreenReaderWhereNorthIs() {
        bearing = 359.6f // rundet auf 360 = Norden
        show(NeedleState(RotationMode.COMPASS))
        assertSays("Blickrichtung oben. Norden ist oben")
        bearing = 270f
        assertSays("Blickrichtung oben. Karte um 270 Grad gedreht")
        bearing = -45f
        assertSays("Blickrichtung oben. Karte um 315 Grad gedreht")
    }

    /** [Stage] stellt nur diese Verdrahtung nach: Nadel und Menü öffnen dasselbe Blatt. */
    @Test
    fun mainScreenOpensTheSheet() {
        val main = File("src/main/java/de/ctreitges/locuscraft").takeIf { it.isDirectory } ?: File("app/src/main/java/de/ctreitges/locuscraft")
        val screen = File(main, "MainScreen.kt").readText()
        assertTrue("Nadel öffnet das Blatt", "onNeedle = { menu = OpenMenu.ROTATION }" in screen)
        assertTrue("Nadel liest den Controller", "needle = location.needle" in screen)
        assertTrue("ein Blatt", "OpenMenu.ROTATION -> RotationSheet(location, requestLocation, close)" in File(main, "MainMenus.kt").readText())
    }

    private companion object {
        /** In der Reihenfolge von [RotationMode]. */
        val OPTIONS = listOf("Norden oben", "Gehrichtung oben", "Blickrichtung oben")
        const val HINT = "Ohne genauen Standort dreht die Karte gerade nach dem Kompass."
    }
}

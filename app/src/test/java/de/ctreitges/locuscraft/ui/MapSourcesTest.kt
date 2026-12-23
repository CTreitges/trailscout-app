package de.ctreitges.locuscraft.ui

import android.view.View
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.ui.components.assertFullyReadable
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * TF-FIXES10 (Abnahme F27): Auf schmalen Bildschirmen fehlte in der Quellenangabe das Wort „OpenAndroMaps“. Sie steht
 * jetzt ganz da und deckt weder Maßstab noch Knöpfe zu; Breiten und Dichten wie auf dem Handy (NACHTRAG N30).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w320dp-h718dp-540dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapSourcesTest {
    @get:Rule
    val rule = createComposeRule()

    private fun showMap(openAndroMaps: Boolean, fontScale: Float = 1f) = rule.show(fontScale) {
        MapScreen(
            mapView = View(ApplicationProvider.getApplicationContext()),
            state = MapScreenState(hasMap = true, follow = FollowState.OFF, openAndroMaps = openAndroMaps),
            actions = MapScreenActions(onFollow = {}),
            insets = PaddingValues(top = 40.dp, bottom = 24.dp),
            emptyMap = {},
            metersPerPixel = { 2.0 },
        )
    }

    private val SemanticsNodeInteraction.bounds: DpRect get() = getUnclippedBoundsInRoot()
    private fun sources(text: String) = rule.onNodeWithText(text, useUnmergedTree = true)
    private fun SemanticsNodeInteraction.lines(): Int {
        val results = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single().lineCount
    }

    private fun DpRect.overlaps(other: DpRect) = left < other.right && other.left < right && top < other.bottom && other.top < bottom

    /** Der ganze Text ist zu lesen, auf der Karte, frei von Maßstab und Knöpfen. */
    private fun assertWhole(fontScale: Float) {
        showMap(openAndroMaps = true, fontScale)
        val sources = sources(OPEN_ANDRO_MAPS)
        sources.assertFullyReadable()
        val text = sources.bounds
        val map = rule.onNodeWithTag(MAP_AREA_TAG).bounds
        assertTrue("$text ragt aus der Karte $map", text.bottom <= map.bottom && text.left >= map.left)
        val scale = rule.onNodeWithContentDescription("Maßstab", substring = true).bounds
        assertTrue("$text deckt den Maßstab $scale zu", text.top >= scale.bottom + 3.dp) // 3 Innenabstand des Maßstabs
        for (button in listOf("Mein Standort", "Karte verkleinern", "Karte vergrößern")) {
            val place = rule.onNodeWithContentDescription(button).bounds
            assertTrue("$text deckt „$button“ $place zu", !text.overlaps(place))
        }
    }

    @Test
    fun wholeOnTheLargestDisplaySize() = assertWhole(1f)

    @Test
    fun wholeOnTheLargestDisplaySizeWithTheLargestFont() = assertWhole(2f)

    @Test
    @Config(qualifiers = "w360dp-h808dp-480dpi")
    fun wholeOnTheSecondLargestDisplaySize() = assertWhole(1f)

    @Test
    @Config(qualifiers = "w360dp-h808dp-480dpi")
    fun wholeOnTheSecondLargestDisplaySizeWithTheLargestFont() = assertWhole(2f)

    /** Wo der Text in eine Zeile passt, bleibt alles, wie es war. */
    @Test
    @Config(qualifiers = "w411dp-h923dp-420dpi")
    fun oneLineAtTheUsualDisplaySize() {
        assertWhole(1f)
        assertEquals("Zeilen", 1, sources(OPEN_ANDRO_MAPS).lines())
    }

    /** MapLibre zeichnet sein Logo darunter (24 dp): eine Zeile an der alten Stelle, auch auf dem schmalsten Bildschirm. */
    @Test
    fun mapLibreKeepsItsLineAboveTheLogo() {
        showMap(openAndroMaps = false, fontScale = 2f)
        val sources = sources("© OpenStreetMap-Mitwirkende")
        sources.assertFullyReadable()
        assertEquals("Zeilen", 1, sources.lines())
        val map = rule.onNodeWithTag(MAP_AREA_TAG).bounds
        val text = sources.bounds
        assertEquals("Unterkante über dem Rand der Karte", 24f + 5f + 2f, (map.bottom - text.bottom).value, 0.6f) // Logo, Abstand, Innenabstand
        assertEquals("Höhe", 16f, (text.bottom - text.top).value, 0.6f)
    }

    private companion object {
        const val OPEN_ANDRO_MAPS = "© OpenStreetMap-Mitwirkende · OpenAndroMaps"
    }
}

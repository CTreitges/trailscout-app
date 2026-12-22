package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.map.MapViewMode
import de.ctreitges.locuscraft.settings.AppSettings
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Blätter „Wandern oder Rad“ und „Berge schattieren“: Wahl kommt an, ohne Voraussetzung gesperrt mit Grund und Hilfe. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapViewSheetTest {
    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf(MapViewState(AppSettings(), oamActive = true, hasElevate = true, demAreas = 0))
    private val log = mutableListOf<String>()
    private val actions = MapViewActions(
        onSettings = { state = state.copy(settings = it) },
        onHelp = { log += it.name },
        onLoadElevation = { log += "laden" },
        onClose = { log += "zu" },
    )

    private fun option(text: String) = rule.onNode(hasText(text) and isSelectable())
    private fun switch(text: String) = rule.onNode(hasText(text) and isToggleable())

    @Test
    fun choosingBikeChangesTheViewAndKeepsTheSheetOpen() {
        rule.show(1f) { MapModeContent(state, actions) }
        option("Wandern").assertIsSelected()
        option("Rad").assertHeightIsAtLeast(48.dp).performClick()
        option("Rad").assertIsSelected()
        option("Wandern").assertIsNotSelected()
        assertEquals(MapViewMode.CYCLING, state.settings.mapMode)
        switch("Markierte Wege kräftig").assertIsOn().performClick().assertIsOff()
        assertEquals(false, state.settings.strongRoutes)
        assertEquals(emptyList<String>(), log)
    }

    @Test
    fun withoutElevateEverythingIsBlockedAndHelpShowsHowToGetIt() {
        state = state.copy(hasElevate = false)
        rule.show(2f) { MapModeContent(state, actions) }
        rule.onNodeWithText("Dafür fehlt der Kartenstil Elevate. Die Hilfe zeigt, wie du ihn holst.").assertIsDisplayed()
        option("Rad").performScrollTo().assertIsNotEnabled().performClick()
        switch("Markierte Wege kräftig").performScrollTo().assertIsNotEnabled()
        assertEquals(AppSettings(), state.settings)
        rule.onNodeWithText("Hilfe dazu").performScrollTo().performClick()
        assertEquals(listOf("zu", HelpPlace.MAPS_AND_DATA.name), log)
    }

    @Test
    fun shadingWorksWithoutElevateAndNamesMissingData() {
        state = state.copy(hasElevate = false)
        rule.show(2f) { HillShadeContent(state, actions) }
        switch("Berge schattieren").performScrollTo().assertIsOff().performClick().assertIsOn()
        assertEquals(true, state.settings.shadeHills)
        rule.onNodeWithText("Dafür braucht die App Höhendaten. Es sind noch keine geladen.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Höhendaten laden oder löschen").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("zu", "laden"), log)
    }

    @Test
    fun shadingNeedsOpenAndroMaps() {
        state = state.copy(oamActive = false, demAreas = 1)
        rule.show(1f) { HillShadeContent(state, actions) }
        rule.onNodeWithText("Das geht nur mit der Karte OpenAndroMaps.").assertIsDisplayed()
        switch("Berge schattieren").assertIsNotEnabled()
        rule.onNodeWithText("Höhendaten sind für 1 Gebiet geladen. Überall sonst bleibt die Karte ohne Schatten.").assertIsDisplayed()
    }
}

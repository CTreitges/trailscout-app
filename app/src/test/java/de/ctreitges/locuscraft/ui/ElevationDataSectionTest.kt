package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasContentDescription
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Abschnitt „Höhendaten“: Gegend der Kartenmitte zuerst, je Gebiet genau ein Knopf. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ElevationDataSectionTest {
    @get:Rule
    val rule = createComposeRule()

    private val nuerburg = GeoPoint(50.34, 6.95)
    private val log = mutableListOf<String>()
    private val actions = ElevationDataActions({ log += "laden $it" }, { log += "abbrechen" }, { log += "gelöscht $it" })

    private fun show(state: ElevationDataState, canShade: Boolean = true) = rule.show(1f) {
        LazyColumn { elevationDataSection(state, shade = false, canShade = canShade, onShade = { log += "Schatten $it" }, actions = actions, onAskDelete = { log += "fragt $it" }) }
    }

    private fun button(label: String) = rule.run {
        onNode(hasScrollAction()).performScrollToNode(hasContentDescription(label))
        onNodeWithContentDescription(label)
    }

    @Test
    fun rowsStartAtTheMapCentreAndKeepOtherLoadedAreas() {
        val state = ElevationDataState(loaded = listOf("N47E011", "N50E006"), center = nuerburg)
        assertEquals(listOf("N50E006", "N50E007", "N49E006", "N49E007", "N47E011"), state.rows)
        assertEquals(listOf("N47E011"), ElevationDataState(loaded = listOf("N47E011")).rows)
        assertEquals(emptyList<String>(), ElevationDataState().rows)
    }

    @Test
    fun eachAreaHasItsButton() {
        show(ElevationDataState(loaded = listOf("N50E006"), center = nuerburg))
        rule.onNodeWithText("Hier ist gerade die Kartenmitte.").assertIsDisplayed()
        rule.onNode(hasText("Berge schattieren") and isToggleable()).performClick()
        button("Höhendaten löschen: Eifel, Aachen, Köln").performClick()
        button("Höhendaten laden: Bonn, Koblenz, Westerwald").performClick()
        assertEquals(listOf("Schatten true", "fragt N50E006", "laden N50E007"), log)
    }

    @Test
    fun whileLoadingOnlyCancelWorks() {
        show(ElevationDataState(center = nuerburg, progress = DownloadProgress("N50E006", 2_000_000, 8_000_000)))
        rule.onNodeWithText("2,0 MB von 8,0 MB geladen (25 %)").assertIsDisplayed()
        rule.onNodeWithText("Abbrechen").performClick()
        button("Höhendaten laden: Bonn, Koblenz, Westerwald").assertIsNotEnabled()
        assertEquals(listOf("abbrechen"), log)
    }

    /** Bergschatten kennt nur OpenAndroMaps: Der Schalter nennt den Grund, statt nichts zu bewirken. */
    @Test
    fun shadingSwitchIsLockedWithAReasonWithoutOpenAndroMaps() {
        show(ElevationDataState(center = nuerburg), canShade = false)
        val reason = ApplicationProvider.getApplicationContext<Context>().getString(R.string.view_needs_oam)
        rule.onNodeWithText(reason).assertIsDisplayed()
        rule.onNode(hasText("Berge schattieren") and isToggleable()).assertIsNotEnabled().performClick()
        assertEquals(emptyList<String>(), log)
    }
}

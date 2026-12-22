package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.LibraryQuery
import de.ctreitges.locuscraft.library.LibraryView
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackKind
import de.ctreitges.locuscraft.track.Elevation
import de.ctreitges.locuscraft.track.ElevationProfile
import de.ctreitges.locuscraft.track.ElevationSample
import de.ctreitges.locuscraft.track.ProfilePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Höhenprofil auf der Track-Seite (M3a Teil 3): Werte als Text, Antippen der Kurve zeigt die Stelle auf der Karte, ohne Höhen ein Hinweis, geplante Route ohne zweiten Aufstiegswert, Vorleser-Aktion „höchster Punkt“.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ElevationUiTest {
    @get:Rule
    val rule = createComposeRule()

    /** 1 km nach Norden, 300 → 400 m (Mitte) → 300 m. */
    private val profile: ElevationProfile = Elevation.profile(
        (0..100).map { i -> ElevationSample(50.0 + i * 10 / 111_195.0, 7.0, 300.0 + 100 - kotlin.math.abs(i - 50) * 2.0) },
    )!!
    /** Geglättet: Gipfel und Ränder etwas abgeflacht, darum aus dem Profil statt fest 400/300. */
    private val extremes = "Höchster Punkt ${Math.round(profile.highest.altitudeM)} m · tiefster ${Math.round(profile.lowest.altitudeM)} m"
    private val eifel = FolderEntity(id = 7, name = "Eifel")
    private val walk = TrackEntity(id = 1, name = "Zollweg", startedAtMillis = 2, folderId = 7)
    private val route = TrackEntity(id = 2, name = "Ahrroute", startedAtMillis = 1, folderId = 7, kind = TrackKind.ROUTE)
    private val spots = mutableListOf<Pair<TrackEntity, ProfilePoint>>()

    private fun showLibrary(load: (TrackEntity) -> ElevationProfile?) {
        val actions = LibraryActions(
            onBack = {}, onFolderVisible = { _, _ -> }, onTrackVisible = { _, _ -> }, onPointVisible = { _, _ -> },
            onShowTrack = {}, onEditPoint = {}, onDeleteTrack = {}, onDeleteFolder = {}, onShare = { _, _ -> }, onImportFile = {},
            loadElevation = { load(it) }, onShowSpot = { t, p -> spots += t to p },
        )
        rule.setContent {
            val groups = LibraryView.apply(Library.groups(listOf(eifel), listOf(walk, route), emptyList()), emptyMap(), LibraryQuery())
            LibraryScreen(groups, emptyMap(), null, actions, query = LibraryQuery())
        }
    }

    @Test
    fun pageShowsValuesAndTapShowsSpotOnMap() {
        showLibrary { profile }
        rule.onNodeWithText("Zollweg").performClick()
        rule.onNodeWithText("Höhenprofil").performScrollTo().assertIsDisplayed()
        val up = Math.round(profile.ascentM)
        val down = Math.round(profile.descentM)
        rule.onNodeWithText("$up m bergauf · $down m bergab").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(extremes).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Ins Profil tippen: zeigt die Stelle auf der Karte.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag(CHART_TAG).performScrollTo().performTouchInput { click(center) }
        assertEquals(1, spots.size)
        assertEquals(walk.id, spots[0].first.id)
        assertEquals(500.0, spots[0].second.distanceM, 15.0) // Mitte der Kurve = Mitte des Wegs
    }

    @Test
    fun tapAtLeftEdgeIsStart() {
        showLibrary { profile }
        rule.onNodeWithText("Zollweg").performClick()
        rule.onNodeWithTag(CHART_TAG).performScrollTo().performTouchInput { click(centerLeft) }
        assertTrue("${spots[0].second.distanceM}", spots[0].second.distanceM < 15.0)
    }

    @Test
    fun trackWithoutHeightsShowsHint() {
        showLibrary { null }
        rule.onNodeWithText("Zollweg").performClick()
        rule.onNodeWithText("Keine Höhenwerte in diesem Track – darum kein Höhenprofil.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag(CHART_TAG).assertDoesNotExist()
    }

    @Test
    fun routeShowsExtremesButNotSecondClimbValue() {
        showLibrary { profile }
        rule.onNodeWithText("Ahrroute").performClick()
        rule.onNodeWithText(extremes).performScrollTo().assertIsDisplayed()
        // Planer-„bergauf“ steht schon in der Zeile darüber; das Profil ergänzt nur den Abstieg (Review PR #27).
        rule.onNodeWithText("m bergauf ·", substring = true).assertDoesNotExist()
        rule.onNodeWithText("${Math.round(profile.descentM)} m bergab").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun loadingKeepsRoomForTheChart() {
        var state by mutableStateOf<ElevationUi>(ElevationUi.Loading)
        rule.setContent { Box(Modifier.testTag("section")) { ElevationContent(state, showClimb = true) {} } }
        val loading = rule.onNodeWithTag("section").fetchSemanticsNode().size.height
        state = ElevationUi.Ready(profile)
        rule.waitForIdle()
        val ready = rule.onNodeWithTag("section").fetchSemanticsNode().size.height
        // Fertiges Profil darf höchstens um die Textzeilen (Werte, Achse, Hinweis) wachsen, nicht um die Kurve.
        val density = rule.density.density
        assertTrue("Laden $loading px, fertig $ready px", ready - loading < 140 * density)
    }

    @Test
    fun screenReaderActionShowsHighestPoint() {
        var picked: ProfilePoint? = null
        rule.setContent { ElevationContent(ElevationUi.Ready(profile), showClimb = true) { picked = it } }
        rule.onNodeWithTag(CHART_TAG).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(profile.highest, picked)
    }
}

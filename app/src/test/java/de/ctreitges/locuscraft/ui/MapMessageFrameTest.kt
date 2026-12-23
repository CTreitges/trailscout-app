package de.ctreitges.locuscraft.ui

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageKind
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Kommt oder geht eine Meldung über einem hohen aufgeklappten Bereich, steht beides schon im ersten Bild an seinem Platz.
 * Sonst springt der Bereich für ein Bild um mehr als 100 dp.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapMessageFrameTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var message by mutableStateOf<TsMessage?>(null)

    /** Oberkanten in Bildpunkten (hier einer je dp), nach jeder fertigen Anordnung eine; ändert sie sich danach noch, sieht man den Sprung. */
    private val detailsTops = mutableListOf<Float>()
    private val messageTops = mutableListOf<Float>()
    private fun record(tops: MutableList<Float>) = Modifier.onGloballyPositioned { tops += it.positionInRoot().y }

    private fun checkFrames(fontScale: Float) {
        val work = sampleWork("Planer").let { sample ->
            BarWork(sample.id, sample.left, sample.middle, sample.right, line = sample.line, details = {
                Box(record(detailsTops).fillMaxWidth().height(1_000.dp))
            })
        }
        rule.show(fontScale) {
            MapScreen(
                mapView = remember { View(ApplicationProvider.getApplicationContext()) },
                state = MapScreenState(hasMap = true, follow = FollowState.OFF, message = message),
                actions = MapScreenActions({}, messagePlace = record(messageTops)),
                insets = PaddingValues(top = 40.dp, bottom = 24.dp),
                work = work,
            )
        }
        rule.onNodeWithText("Planer").performClick()
        rule.waitForIdle()
        val alone = detailsTops.last()

        change(TsMessage(TsMessageKind.INFO, rule.activity.getString(R.string.location_denied)))
        val beside = detailsTops.last()
        assertTrue("Der Bereich macht der Meldung keinen Platz: $alone, $beside", beside > alone + 1)
        assertEquals("Meldung kommt, Bereich", listOf(beside), detailsTops.distinct())
        assertEquals("Meldung kommt, Meldung", listOf(messageTops.last()), messageTops.distinct())

        change(null)
        assertEquals("Meldung geht, Bereich", listOf(alone), detailsTops.distinct())
    }

    private fun change(to: TsMessage?) {
        rule.runOnIdle { detailsTops.clear(); messageTops.clear(); message = to }
        rule.waitForIdle()
    }

    @Test fun panelStandsFromTheFirstFrame() = checkFrames(1f)
    @Test fun panelStandsFromTheFirstFrameWithLargeFont() = checkFrames(2f)
}

package de.ctreitges.locuscraft.ui

import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.navigation.Beeline
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageKind
import de.ctreitges.locuscraft.ui.components.firstLine
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Abnahme F15: Bei Schrift 200 % lagen „Verwerfen“ und „Schließen“ nach „Stopp“ unter dem Rand. In jedem Zustand des Felds und
 * jeder Größe stehen beide ganz da, ohne zu rollen, und darüber mindestens eine Zeile Text. Die übrigen Knöpfe rollen nur mit, wenn
 * eine Zeile und alle Knöpfe rechnerisch nicht passen, und werden durch Rollen ganz sichtbar. Reicht der Platz auch ganz ohne Karte
 * nicht (hohe Abbiege-Karte, Meldung), rollen die beiden mit: Erreichbar bleibt jeder Knopf.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FinishedPanelButtonsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun text(id: Int) = context.getString(id)

    private var fontScale by mutableStateOf(1f)
    private var navigation by mutableStateOf<NavState?>(null)
    private var work by mutableStateOf<BarWork?>(null)
    private var finished by mutableStateOf<FinishedRecording?>(null)
    private var message by mutableStateOf<TsMessage?>(null)

    /** So viel höher sind Abbiege-Karte und Leiste, als das Werkzeug sie misst; beide wachsen über den Rand zur Systemleiste. */
    private var cardExtra by mutableStateOf(0.dp)
    private var barExtra by mutableStateOf(0.dp)

    /** Jeder Zustand beginnt frisch, sonst bliebe der Text vom vorigen gerollt. */
    private var round by mutableIntStateOf(0)
    private val called = mutableListOf<String>()

    /** Höhe für eine Zeile Text und alle Knöpfe, vom Feld gemeldet; dass sie stimmt, prüft [buttonsRollOnlyBelowTheLeastHeight]. */
    private var needs = 0.dp

    /** Kleinste Höhe, in der „Verwerfen“ und „Schließen“ stehen und jeder andere Knopf ganz in den rollenden Teil passt; ebenso gemeldet und geprüft. */
    private var least = 0.dp

    /** Der höchste Knopf. */
    private var tallest = 0.dp
    private var given by mutableStateOf(0.dp)

    private val guiding = NavState(
        GuidanceView(
            isTrack = true, title = null, line = emptyList(), lineVersion = 0, nextTurn = null, remainingM = 401.0, remainingS = null,
            off = false, offsetM = 3.0, rerouting = false, beeline = null, finished = false, waitingForFix = false,
        ),
    )
    private val offTrack = NavState(guiding.view.copy(off = true, offsetM = 60.0, beeline = Beeline(120.0, 40.0)))
    private val ways = mapOf("aus" to null, "auf dem Track" to guiding, "abseits" to offTrack)
    private val actions = FinishedRecordingActions(
        { called += "rename" }, { called += "continue" }, { called += "discard" }, { called += "retry" }, { called += "close" },
        { called += "allow" }, { called += "storage" },
    )

    private val saved = FinishedRecording(
        TrackEntity(id = 2, name = "Aufzeichnung 22.12.", startedAtMillis = 10, state = TrackState.SAVED), distanceM = 4_200.0, durationMillis = 3_600_000,
    )
    private val unsaved = saved.copy(track = saved.track.copy(state = TrackState.STOPPED), problem = FinishProblem.NOT_SAVED)
    private val long = saved.copy(
        track = saved.track.copy(name = "Mit Oma und Opa von der Burg Eltz über den Moselsteig bis nach Treis-Karden und zurück"),
        hiddenFolder = "Urlaub an der Mosel mit der ganzen Familie",
    )
    private val states = mapOf(
        "gespeichert" to saved,
        "langer Name, Ordner ausgeblendet" to long,
        "nicht gespeichert" to unsaved,
        "ohne Erlaubnis" to long.copy(problem = FinishProblem.NO_PERMISSION),
        "nicht gespeichert, ohne Erlaubnis" to unsaved.copy(problem = FinishProblem.NO_PERMISSION),
        "hat nicht geklappt" to long.copy(problem = FinishProblem.ACTION_FAILED),
        "nicht gespeichert, hat nicht geklappt" to unsaved.copy(problem = FinishProblem.ACTION_FAILED),
    )

    /** Weitere Knöpfe des Zustands und was sie auslösen. */
    private fun others(state: FinishedRecording) = buildMap {
        when (state.problem) {
            FinishProblem.NO_PERMISSION -> put(text(R.string.rec_action_allow), "allow")
            FinishProblem.NOT_SAVED, FinishProblem.ACTION_FAILED -> put(text(R.string.rec_action_storage), "storage")
            null -> Unit
        }
        if (state.saved) put(text(R.string.form_recording_rename), "rename") else put(text(R.string.form_recording_retry), "retry")
        put(text(R.string.save_continue), "continue")
    }

    private val inPanel = hasAnyAncestor(hasTestTag(PANEL_TAG))
    private fun button(label: String) = rule.onNode(hasText(label) and hasClickAction() and inPanel)
    private fun SemanticsNodeInteraction.whole() = with(rule.density) { fetchSemanticsNode().size.height.toDp() }
    private fun SemanticsNodeInteraction.visible() = with(rule.density) { fetchSemanticsNode().boundsInRoot.height.toDp() }
    private fun SemanticsNodeInteraction.notWhole() = visible() < whole() - 0.5.dp || whole() < 47.5.dp

    @Composable
    private fun Panel(shown: FinishedRecording, modifier: Modifier = Modifier) {
        val heights = LocalFinishedHeights.current
        val asks = Modifier.layout { panel, constraints ->
            needs = panel.minIntrinsicHeight(constraints.maxWidth).toDp()
            least = heights.least.toDp()
            tallest = heights.button.toDp()
            panel.measure(constraints).let { layout(it.width, it.height) { it.place(0, 0) } }
        }
        Box(modifier.testTag(PANEL_TAG).then(asks)) { FinishedRecordingPanel(shown, actions) }
    }

    private fun title(shown: FinishedRecording) = rule.onNode(
        hasText(text(if (shown.saved) R.string.form_recording_saved else R.string.rec_save_failed_title)) and inPanel, useUnmergedTree = true,
    )

    /** Die übrigen Knöpfe, notfalls herangerollt, ganz zu sehen und mit Wirkung. */
    private fun checkOthers(shown: FinishedRecording, check: (Boolean, () -> String) -> Unit) {
        for ((label, effect) in others(shown)) {
            val node = button(label)
            if (node.notWhole()) runCatching { node.performScrollTo() } // steht er fest, gibt es nichts zu rollen
            check(!node.notWhole()) { "„$label“ nicht erreichbar, nur ${node.visible()} von ${node.whole()}" }
            called.clear()
            node.performClick()
            check(called == listOf(effect)) { "„$label“ wirkt nicht" }
        }
    }

    private fun fixed(shown: FinishedRecording) = listOfNotNull(text(R.string.save_discard), text(R.string.base_message_close).takeIf { shown.saved })

    /** „Verwerfen“ samt Rückfrage und „Schließen“ wirken. */
    private fun checkFixed(shown: FinishedRecording, check: (Boolean, () -> String) -> Unit) {
        val (discard, close) = fixed(shown).let { it.first() to it.getOrNull(1) }
        if (button(discard).notWhole()) runCatching { button(discard).performScrollTo() }
        if (!button(discard).notWhole()) {
            called.clear()
            button(discard).performClick()
            val confirm = rule.onNode(hasText(discard) and hasClickAction() and hasAnyAncestor(isDialog()))
            val asked = runCatching { confirm.performClick() }.isSuccess
            rule.waitForIdle()
            check(asked && called == listOf("discard")) { "„$discard“ wirkt nicht (Rückfrage $asked, $called)" }
        }
        if (close == null) return
        if (button(close).notWhole()) runCatching { button(close).performScrollTo() }
        if (!button(close).notWhole()) {
            called.clear()
            button(close).performClick()
            check(called == listOf("close")) { "„$close“ wirkt nicht" }
        }
    }

    /** Reicht der Platz auch für „Verwerfen“ und „Schließen“ mit einem ganzen Knopf darüber nicht, rollen alle Knöpfe und bleiben erreichbar. */
    @Test
    fun everythingRollsBelowTheSmallestHeight() {
        rule.show(2f) { key(round) { finished?.let { Panel(it, Modifier.width(240.dp).height(given)) } } }
        val failures = mutableListOf<String>()
        for ((state, shown) in states) for (case in listOf("kleinste Höhe", "ein Bildpunkt darunter", "nur ein Knopf hoch")) {
            rule.runOnIdle { finished = shown; given = 600.dp; round++ }
            rule.waitForIdle()
            val enough = case == "kleinste Höhe"
            rule.runOnIdle { given = if (enough) least else if (case == "nur ein Knopf hoch") tallest else least - 1.dp; round++ }
            rule.waitForIdle()
            fun check(ok: Boolean, problem: () -> String) {
                if (!ok) failures += "$state, $case ($given): ${problem()}"
            }
            check(tallest == (others(shown).keys + fixed(shown)).maxOf { button(it).whole() }) { "höchster Knopf falsch gemeldet: $tallest" }
            val standing = fixed(shown).none { button(it).notWhole() }
            check(standing == enough) { "„Verwerfen“ und „Schließen“ stehen: $standing" }
            checkOthers(shown, ::check)
            for (label in fixed(shown)) {
                if (button(label).notWhole()) runCatching { button(label).performScrollTo() }
                check(!button(label).notWhole()) { "„$label“ nicht erreichbar, nur ${button(label).visible()} von ${button(label).whole()}" }
            }
            checkFixed(shown, ::check)
        }
        assertTrue("${failures.size} Fehler:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    /** Genau so hoch, wie eine Zeile und alle Knöpfe brauchen: Alles steht. Ein Pixel weniger: Nur „Verwerfen“ und „Schließen“ stehen. */
    @Test
    fun buttonsRollOnlyBelowTheLeastHeight() {
        rule.show(2f) { key(round) { finished?.let { Panel(it, Modifier.width(240.dp).height(given)) } } }
        // So schmal, dass die Knöpfe mehr als eine Reihe brauchen: Sonst passte neben der festen Reihe kein Knopf mehr zum Rollen.
        val failures = mutableListOf<String>()
        for ((state, shown) in states) for (short in listOf(0.dp, 1.dp)) {
            rule.runOnIdle { finished = shown; given = 600.dp; round++ }
            rule.waitForIdle()
            rule.runOnIdle { given = needs - short; round++ }
            rule.waitForIdle()
            fun check(ok: Boolean, problem: () -> String) {
                if (!ok) failures += "$state, $given: ${problem()}"
            }
            val rolling = others(shown).keys.filter { button(it).notWhole() }
            if (short == 0.dp) {
                val line = title(shown).firstLine()
                check(rolling.isEmpty()) { "$rolling stehen nicht, obwohl der Platz reicht" }
                check(line.isWhole) { "nur ${line.visible} Text, eine Zeile braucht ${line.whole}" }
                check(title(shown).visible() == line.whole) { "mehr als eine Zeile zugesagt: ${title(shown).visible()}" }
            } else {
                check(rolling.isNotEmpty()) { "alle Knöpfe stehen, obwohl der Platz fehlt" }
            }
            for (label in fixed(shown)) {
                check(!button(label).notWhole()) { "„$label“ nur ${button(label).visible()} von ${button(label).whole()}" }
            }
            checkOthers(shown, ::check)
        }
        assertTrue("${failures.size} Fehler:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    private fun showMap() {
        rule.show(1f) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                key(round) {
                    MapScreen(
                        mapView = remember { View(context) },
                        state = MapScreenState(hasMap = true, follow = FollowState.OFF, message = message),
                        actions = MapScreenActions({}),
                        insets = PaddingValues(top = STATUS_BAR + cardExtra, bottom = 24.dp + barExtra),
                        work = work,
                        navigation = navigation?.let { NavigationUi(it, {}, {}, {}) },
                        finishedPanel = finished?.let { { Panel(it) } },
                    )
                }
            }
        }
    }

    private fun show(font: Float, nav: NavState?, planning: Boolean, shown: FinishedRecording, said: TsMessage? = null) {
        rule.runOnIdle {
            fontScale = font
            navigation = nav
            work = if (planning) sampleWork("Planer") else null
            finished = shown
            message = said
            round++
        }
        rule.waitForIdle()
    }

    /**
     * Jeder Knopf des Felds ist zu sehen oder durch Rollen ganz erreichbar und wirkt. „Verwerfen“ und „Schließen“ rollen nur mit, wenn der
     * Platz auch ganz ohne Karte nicht reicht.
     */
    private fun checkButtons(shown: FinishedRecording, nav: NavState?, check: (Boolean, () -> String) -> Unit) {
        val panel = rule.onNode(hasTestTag(PANEL_TAG))
        check(panel.visible() >= tallest) { "Feld nur ${panel.visible()} hoch, ein Knopf braucht $tallest" }
        val cut = fixed(shown).filter { button(it).notWhole() }
        val room = panel.visible() + freeAbove(panel, nav)
        check(cut.isEmpty() || least > room) { "$cut nur ${cut.map { button(it).visible() }} zu sehen, obwohl $least in $room passen" }
        checkOthers(shown, check)
        for (label in fixed(shown)) {
            if (button(label).notWhole()) runCatching { button(label).performScrollTo() }
            check(!button(label).notWhole()) { "„$label“ nicht erreichbar, nur ${button(label).visible()} von ${button(label).whole()}" }
        }
        checkFixed(shown, check)
    }

    /** Rollt die ganze Leiste samt Feld? Die Rollbereiche im Feld liegen unter [PANEL_TAG] und zählen nicht. */
    private fun stripRolls() = rule.onAllNodes(hasTestTag(PANEL_TAG) and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()

    private fun checkEveryState() {
        showMap()
        val failures = mutableListOf<String>()
        for (font in listOf(1f, 1.3f, 2f)) for ((way, nav) in ways) for (planning in listOf(false, true)) for ((state, shown) in states) {
            show(font, nav, planning, shown)
            val name = "${(font * 100).toInt()} %, Navigation $way, Planer $planning, $state"
            fun check(ok: Boolean, problem: () -> String) {
                if (!ok) failures += "$name: ${problem()}"
            }
            val title = title(shown)
            val line = title.firstLine()
            check(line.isWhole) { "nur ${line.visible} Text, eine Zeile braucht ${line.whole}" }
            // Mitrollen dürfen die übrigen Knöpfe nur, wenn sonst weniger als 96 dp Karte frei blieben. Rollt die Leiste, darf sie dafür weichen.
            val rolling = others(shown).keys.filter { button(it).notWhole() }
            val stripRolls = stripRolls()
            val map = rule.onNode(hasTestTag(MAP_AREA_TAG))
            val panel = rule.onNode(hasTestTag(PANEL_TAG))
            val most = if (stripRolls) {
                with(rule.density) { (rule.onRoot().fetchSemanticsNode().size.height - map.fetchSemanticsNode().positionInRoot.y).toDp() } - LEAST_MAP
            } else {
                map.visible() + panel.whole() - LEAST_MAP - if (nav != null) 0.dp else STATUS_BAR
            }
            // Einzige Ausnahme von den 96 dp: Ein mitrollender Knopf passte sonst nicht ganz in den rollenden Teil. Dann ist das Feld genau so
            // hoch wie dafür nötig, oder es rollt ganz, weil auch das ohne Karte nicht passt (geprüft in [checkButtons]).
            val standing = fixed(shown).none { button(it).notWhole() }
            val buttonsFirst = least > most && (panel.whole() == least || !standing)
            check(panel.whole() <= most || buttonsFirst) { "Feld ${panel.whole()} hoch, mit $LEAST_MAP Karte passen nur $most, nötig sind $least" }
            check(rolling.isEmpty() || needs > most) { "$rolling rollen mit, obwohl $needs in $most passen" }
            if (standing) for (label in fixed(shown)) {
                check(title.fetchSemanticsNode().boundsInRoot.bottom <= button(label).fetchSemanticsNode().boundsInRoot.top) { "Text nicht über „$label“" }
            }
            checkButtons(shown, nav, ::check)
        }
        assertTrue("${failures.size} Fehler:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun buttonsAreWholeUpright() = checkEveryState()
    @Test @Config(qualifiers = "w320dp-h680dp") fun buttonsAreWholeOnTheLargestDisplaySize() = checkEveryState()
    @Test @Config(qualifiers = "w411dp-h450dp") fun buttonsAreWholeOnASplitScreen() = checkEveryState()
    @Test @Config(qualifiers = "w923dp-h411dp-land") fun buttonsAreWholeInLandscape() = checkEveryState()

    /** „Punkt hier“ mit „Rückgängig“, eine kurze Meldung ohne Knopf und die längste der App mit Knopf. */
    private val messages = mapOf(
        "ohne" to null,
        "Punkt hier" to TsMessage(TsMessageKind.SUCCESS, context.getString(R.string.quick_point_saved, "Punkt 14:05"), text(R.string.quick_point_undo)),
        "kein Standort" to TsMessage(TsMessageKind.INFO, text(R.string.quick_point_no_fix)),
        "Standort abgelehnt" to TsMessage(TsMessageKind.INFO, text(R.string.location_denied), text(R.string.location_open_settings)),
    )

    /**
     * Mit und ohne Meldung auf der Karte bleibt jeder Knopf des Felds erreichbar, und die Meldung behält eine Zeile und ihre Knöpfe.
     */
    private fun checkBesideMessages() {
        showMap()
        val failures = mutableListOf<String>()
        for (font in listOf(1f, 2f)) for ((said, shownMessage) in messages) for ((way, nav) in ways) for (planning in listOf(false, true)) {
            for (state in listOf("gespeichert", "hat nicht geklappt")) {
                val shown = states.getValue(state)
                show(font, nav, planning, shown, shownMessage)
                val name = "${(font * 100).toInt()} %, Meldung $said, Navigation $way, Planer $planning, $state"
                fun check(ok: Boolean, problem: () -> String) {
                    if (!ok) failures += "$name: ${problem()}"
                }
                if (shownMessage != null) checkMessage(shownMessage, ::check)
                checkButtons(shown, nav, ::check)
            }
        }
        assertTrue("${failures.size} Fehler:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    private val inMessage = hasAnyAncestor(hasTestTag(MAP_MESSAGE_TAG))

    /** Karte über dem Feld, die nicht unter Statusleiste oder Meldung liegt; ihr Abstand zum Feld zählt bis auf 8 dp mit. */
    private fun freeAbove(panel: SemanticsNodeInteraction, nav: NavState?) = with(rule.density) {
        val top = rule.onNode(hasTestTag(MAP_AREA_TAG)).fetchSemanticsNode().positionInRoot.y.toDp() + if (nav == null) STATUS_BAR else 0.dp
        val covered = rule.onAllNodes(hasTestTag(MAP_MESSAGE_TAG)).fetchSemanticsNodes().firstOrNull()?.let { it.size.height.toDp() + 8.dp } ?: 0.dp
        panel.fetchSemanticsNode().boundsInRoot.top.toDp() - top - covered
    }

    private fun checkMessage(message: TsMessage, check: (Boolean, () -> String) -> Unit) {
        val line = rule.onNode(hasText(message.text) and inMessage, useUnmergedTree = true).firstLine()
        check(line.isWhole) { "nur ${line.visible} Meldung, eine Zeile braucht ${line.whole}" }
        for (label in listOfNotNull(text(R.string.base_message_close), message.actionLabel)) {
            val node = rule.onNode(hasText(label) and hasClickAction() and inMessage)
            check(!node.notWhole()) { "„$label“ der Meldung nur ${node.visible()} von ${node.whole()}" }
        }
    }

    @Test fun reachableBesideMessagesUpright() = checkBesideMessages()
    @Test @Config(qualifiers = "w320dp-h680dp") fun reachableBesideMessagesOnTheLargestDisplaySize() = checkBesideMessages()
    @Test @Config(qualifiers = "w320dp-h645dp") fun reachableBesideMessagesJustAboveALowScreen() = checkBesideMessages()
    @Test @Config(qualifiers = "w411dp-h450dp") fun reachableBesideMessagesOnASplitScreen() = checkBesideMessages()
    @Test @Config(qualifiers = "w923dp-h411dp-land") fun reachableBesideMessagesInLandscape() = checkBesideMessages()

    /** Platz in der unteren Leiste; „Mitte“ steht beim Planen dort, wo sonst das Menü ist. */
    private fun barPlace(planning: Boolean) =
        rule.onNode(hasText(if (planning) "Mitte" else text(R.string.shell_menu)) and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG)))

    private fun mapTop() = with(rule.density) { rule.onNode(hasTestTag(MAP_AREA_TAG)).fetchSemanticsNode().positionInRoot.y.toDp() }

    /** Um so viel ist die Abbiege-Karte hier niedriger als am Handy ([PHONE_CARD]); in der CI 0, dort bricht der Text wirklich um. */
    private fun missingLines(font: Float, nav: NavState?): Dp {
        if (font < 2f || nav != offTrack || context.resources.configuration.screenWidthDp != 320) return 0.dp
        show(font, nav, false, saved)
        return (PHONE_CARD - mapTop()).coerceAtLeast(0.dp)
    }

    /**
     * Abbiege-Karte oder Leiste sind bis zu 80 dp höher als gemessen (CI-Lauf 14: 44 dp, eine Zeile mehr): Jeder Knopf des Felds bleibt
     * erreichbar, das Feld ist nie niedriger als ein Knopf, und auch die untere Leiste lässt sich noch bedienen.
     */
    private fun checkTallerParts() {
        showMap()
        val tall = context.resources.configuration.screenHeightDp > 640
        val failures = mutableListOf<String>()
        for (font in listOf(1f, 2f)) for ((way, nav) in ways) {
            cardExtra = 0.dp
            barExtra = 0.dp
            val lines = missingLines(font, nav)
            for (extra in 0..80 step 20) for (part in listOf("Karte", "Leiste")) {
                if (part == "Karte" && nav == null || part == "Leiste" && extra == 0 && nav != null) continue
                rule.runOnIdle {
                    cardExtra = lines + if (part == "Karte") extra.dp else 0.dp
                    barExtra = if (part == "Leiste") extra.dp else 0.dp
                }
                for (planning in listOf(false, true)) for (state in listOf("gespeichert", "hat nicht geklappt")) for (said in listOf("ohne", "Punkt hier")) {
                    val shown = states.getValue(state)
                    show(font, nav, planning, shown, messages[said])
                    val name = "${(font * 100).toInt()} %, $part $extra dp höher, Meldung $said, Navigation $way, Planer $planning, $state"
                    fun check(ok: Boolean, problem: () -> String) {
                        if (!ok) failures += "$name: ${problem()}"
                    }
                    messages[said]?.let { checkMessage(it, ::check) }
                    if (tall && said == "ohne" && stripRolls()) {
                        // Auch jetzt weicht die Karte nur unter 96 dp, wenn die Knöpfe den Platz brauchen.
                        val panel = rule.onNode(hasTestTag(PANEL_TAG))
                        val needed = panel.visible() == least || fixed(shown).any { button(it).notWhole() }
                        check(needed || freeAbove(panel, nav) >= LEAST_MAP) { "nur ${freeAbove(panel, nav)} Karte, Feld ${panel.visible()}, nötig $least" }
                    }
                    checkButtons(shown, nav, ::check)
                    val place = barPlace(planning)
                    if (place.notWhole()) runCatching { place.performScrollTo() }
                    check(!place.notWhole()) { "untere Leiste nicht erreichbar, nur ${place.visible()} von ${place.whole()}" }
                }
            }
        }
        assertTrue("${failures.size} Fehler:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun reachableWithTallerPartsUpright() = checkTallerParts()
    @Test @Config(qualifiers = "w320dp-h680dp") fun reachableWithTallerPartsOnTheLargestDisplaySize() = checkTallerParts()
    @Test @Config(qualifiers = "w320dp-h645dp") fun reachableWithTallerPartsJustAboveALowScreen() = checkTallerParts()
    @Test @Config(qualifiers = "w411dp-h450dp") fun reachableWithTallerPartsOnASplitScreen() = checkTallerParts()
    @Test @Config(qualifiers = "w923dp-h411dp-land") fun reachableWithTallerPartsInLandscape() = checkTallerParts()

    private fun panelTop() = with(rule.density) { rule.onNode(hasTestTag(PANEL_TAG)).fetchSemanticsNode().positionInRoot.y.toDp() }

    /** Andere Abbiege-Karte im selben Bildschirm, anders als [show] ohne Neuaufbau. */
    private fun card(nav: NavState, extra: Dp) {
        rule.runOnIdle { navigation = nav; cardExtra = extra }
        rule.waitForIdle()
    }

    /** Wer im Feld bis „Weiter aufzeichnen“ gerollt hat, sieht den Knopf auch noch, wenn stattdessen die ganze Leiste rollt. */
    @Test
    @Config(qualifiers = "w320dp-h645dp")
    fun scrolledButtonStaysInViewWhenTheStripStartsRolling() {
        showMap()
        val shown = states.getValue("hat nicht geklappt")
        show(2f, guiding, true, shown)
        val last = button(others(shown).keys.last())
        val natural = mapTop()
        val end = panelTop() + rule.onNode(hasTestTag(PANEL_TAG)).whole()
        card(guiding, end - least - 10.dp - natural)
        assertTrue("„Weiter aufzeichnen“ steht schon da", !stripRolls() && last.notWhole())
        last.performScrollTo()
        assertTrue("nicht herangerollt", !last.notWhole())
        card(guiding, end - tallest + 20.dp - natural)
        assertTrue("Die Leiste rollt nicht", stripRolls())
        assertTrue("„Weiter aufzeichnen“ nur noch ${last.visible()} von ${last.whole()}", !last.notWhole())
    }

    /**
     * Wird die Abbiege-Karte hoch, rollt die ganze Leiste; wird sie wieder niedrig, nur noch das Feld. Dabei bleiben die Rollstelle der
     * Leiste und eine offene Rückfrage stehen. Ein neues Feld beginnt wieder oben.
     */
    @Test
    @Config(qualifiers = "w320dp-h645dp")
    fun placeAndQuestionSurviveTheSwitchToARollingStrip() {
        showMap()
        val high = missingLines(2f, offTrack) + 40.dp // auch mit einzeiligen Knöpfen zu wenig für das Feld
        show(2f, offTrack, true, saved)

        card(offTrack, high)
        assertTrue("hohe Abbiege-Karte: Die Leiste rollt nicht", stripRolls())
        val start = panelTop()
        barPlace(planning = true).performScrollTo()
        val rolled = panelTop()
        assertTrue("nicht gerollt: $start, $rolled", rolled < start)
        card(guiding, 0.dp)
        assertTrue("niedrige Abbiege-Karte: Die Leiste rollt noch", !stripRolls())
        card(offTrack, high)
        assertEquals("Rollstelle", rolled, panelTop())

        val discard = text(R.string.save_discard)
        val confirm = rule.onNode(hasText(discard) and hasClickAction() and hasAnyAncestor(isDialog()))
        button(discard).performScrollTo().performClick()
        for ((nav, extra) in listOf(guiding to 0.dp, offTrack to high)) {
            card(nav, extra)
            confirm.assertExists("Rückfrage weg, Leiste rollt: ${stripRolls()}")
        }
        called.clear()
        confirm.performClick()
        rule.waitForIdle()
        assertEquals(listOf("discard"), called)

        barPlace(planning = true).performScrollTo()
        rule.runOnIdle { finished = null }
        rule.waitForIdle()
        rule.runOnIdle { finished = saved } // dasselbe Feld wie bei [start]: „nicht gespeichert“ ist am Handy niedriger
        rule.waitForIdle()
        assertTrue("Die Leiste rollt nicht", stripRolls())
        assertEquals("Ein neues Feld beginnt oben", start, panelTop())
    }

    /** Endet der Planer, reicht der Platz wieder: Die untere Leiste steht ganz da, ohne zu rollen, genau wie frisch aufgebaut. */
    @Test
    @Config(qualifiers = "w320dp-h645dp")
    fun stripStandsAgainWhenThePlannerEnds() {
        fun places() = listOf(mapTop(), panelTop(), with(rule.density) { barPlace(planning = false).fetchSemanticsNode().positionInRoot.y.toDp() })
        showMap()
        rule.runOnIdle { cardExtra = -STATUS_BAR }
        show(2f, offTrack, false, saved)
        // Ohne Planer passt der höchste Knopf gerade noch unter die Abbiege-Karte, mit der Zeile des Planers nicht mehr.
        val card = panelTop() + rule.onNode(hasTestTag(PANEL_TAG)).whole() - tallest - 4.dp
        val extra = card - mapTop() - STATUS_BAR
        rule.runOnIdle { cardExtra = extra }
        show(2f, offTrack, false, saved)
        assertTrue("Ohne Planer rollt die Leiste", !stripRolls())
        val fresh = places()

        show(2f, offTrack, true, saved)
        assertTrue("Mit Planer rollt die Leiste nicht", stripRolls())
        rule.runOnIdle { work = null }
        rule.waitForIdle()
        assertTrue("Der Planer ist zu Ende, die Leiste rollt noch", !stripRolls())
        val menu = barPlace(planning = false)
        assertTrue("untere Leiste nur ${menu.visible()} von ${menu.whole()} zu sehen", !menu.notWhole())
        assertEquals("Karte, Feld und Leiste stehen anders als frisch aufgebaut", fresh, places())
    }

    private companion object {
        const val PANEL_TAG = "finished_panel"
        val STATUS_BAR = 40.dp

        /** So viel Karte bleibt neben dem Feld frei, bis auf die Ausnahme in [checkEveryState] (docs/design/ux-spec.md §4). */
        val LEAST_MAP = 96.dp

        /** Abbiege-Karte „Track verlassen“ am Handy, 320 dp breit, 200 %: sieben Zeilen zu 44 dp und Rand (CI-Lauf 14). */
        val PHONE_CARD = 356.dp
    }
}

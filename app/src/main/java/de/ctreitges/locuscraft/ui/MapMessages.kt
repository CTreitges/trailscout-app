package de.ctreitges.locuscraft.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationBanner
import de.ctreitges.locuscraft.location.LocationStatus
import de.ctreitges.locuscraft.location.PointHere
import de.ctreitges.locuscraft.recording.ProblemAction
import de.ctreitges.locuscraft.recording.RecordingGap
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.recording.RecordingTexts
import de.ctreitges.locuscraft.share.LocationShare
import de.ctreitges.locuscraft.ui.components.SUCCESS_MESSAGE_MS
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageKind
import de.ctreitges.locuscraft.ui.library.DeletedItem
import de.ctreitges.locuscraft.ui.library.HiddenPoint
import de.ctreitges.locuscraft.ui.library.TAP_PAUSE_MS
import de.ctreitges.locuscraft.ui.library.UndoDelete
import de.ctreitges.locuscraft.ui.library.Undoable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.abs

/**
 * Was auf der Karte gemeldet werden kann, in der Reihenfolge des Vorrangs (map-screen.md §2.6). Fehler und alles mit Knopf
 * gehen [IMPORTING] trotzdem vor ([MapMessages.pick]).
 */
enum class MapNotice { IMPORTING, RECORD_NEEDS_PRECISE, EVENT, NOT_STARTED, GAP, EXPLAIN, DENIED, LOCATION_OFF, HIDDEN, SEARCHING, APPROXIMATE }

/** Der eine Knopf neben „Schließen“. */
enum class NoticeAction(@param:StringRes val label: Int) {
    UNDO(R.string.quick_point_undo),
    SHOW_FOLDER(R.string.show_folder),
    ALLOW_LOCATION(R.string.location_continue),
    APP_SETTINGS(R.string.location_open_settings),
    LOCATION_SETTINGS(R.string.rec_action_location_on),
    SAVE_ANYWAY(R.string.fix4_point_save_anyway),
}

/** Zustände, aus denen sich Hinweise ergeben; sie stehen, solange ihr Grund besteht. */
data class NoticeConditions(
    val importing: Boolean = false,
    /** Warum „Aufzeichnen“ nicht ging. */
    val notStarted: RecordingProblem? = null,
    val gap: RecordingGap? = null,
    val banner: LocationBanner = LocationBanner.NONE,
    val status: LocationStatus = LocationStatus.NONE,
    val follow: FollowState = FollowState.OFF,
    /** Aufzeichnung oder Navigation zeigt fehlendes GPS schon selbst; dann nur melden, wenn die Karte folgen soll. */
    val running: Boolean = false,
)

/**
 * Eine Meldung, solange sie ansteht. Ihre Knöpfe nehmen erst [TAP_PAUSE_MS], nachdem sie an ihrem Platz zu sehen ist,
 * Tipps an ([ready], setzen nur [MessageTouch] und sein [MessagePlace]), gleich, was vorher da stand: Ein zweiter Tipp auf die alte Meldung oder auf den Bildschirm
 * darüber trifft nie den Knopf der neuen. Darum bei jedem Erscheinen ein neues Objekt.
 */
sealed class Shown {
    /** Der Vorgang, den der Knopf dieser Meldung trifft („Rückgängig“, „Einblenden“). */
    abstract val undo: Undoable?
    var ready by mutableStateOf(false)
        internal set

    /** Abgewiesene Tipps; jeder startet in [MessageTouch] die Sekunde neu. */
    internal var refused by mutableIntStateOf(0)
        private set

    /** Jeder Knopf der Meldung fragt hier, ob der Tipp gilt. Ruht er noch, beginnt seine Ruhe von vorn. */
    internal fun takesTap(): Boolean {
        if (!ready) refused++
        return ready
    }
}

/** Die eine Meldung, die gerade auf der Karte zu sehen ist. */
class ShownNotice(
    val notice: MapNotice,
    val message: TsMessage,
    val action: NoticeAction? = null,
    val problemAction: ProblemAction? = null,
    override val undo: Undoable? = null,
    /** Das Ereignis dahinter; nur [MapMessages] vergleicht damit. */
    internal val source: Any? = null,
) : Shown()

/** Meldung in der Bibliothek und der Suche: Text, mit Knopf auch der Vorgang dazu; [source] wie bei [ShownNotice]. */
class RecentMessage(val text: String, override val undo: Undoable? = null, internal val source: Any? = null) : Shown()

/** Was Schließen und Knopf außerhalb der Meldungen bewirken (Activity). */
class NoticeEffects(
    val undo: (Undoable) -> Unit = {},
    /** „Rückgängig“ ist vorbei: lange genug gezeigt oder geschlossen. */
    val forgetUndo: (Undoable) -> Unit = {},
    val allowLocation: () -> Unit = {},
    val openAppSettings: () -> Unit = {},
    val openLocationSettings: () -> Unit = {},
    /** „Punkt hier“ trotz grober Position; dazu die Genauigkeit in Metern, die in der Meldung stand. */
    val savePointAnyway: (saidM: Float?) -> Unit = {},
    val dismissBanner: () -> Unit = {},
    val clearNotStarted: () -> Unit = {},
    val problem: (ProblemAction) -> Unit = {},
)

/**
 * Meldungen des Kartenbildschirms: das jüngste Ereignis („Punkt gespeichert“) und die Hinweise aus dem Zustand. Es steht
 * immer nur eine da. Ein neues Ereignis ersetzt das alte; weggetippte Hinweise kommen erst wieder, wenn ihr Grund
 * zwischendurch weg war.
 *
 * Gelöschtes meldet sich anders: Solange es in [deletions] wartet, steht seine Meldung mit „Rückgängig“ da, sobald kein
 * Ereignis davor steht. Eine andere Meldung verdrängt es also nur vorübergehend.
 */
class MapMessages(private val resources: Resources, private val deletions: UndoDelete = UndoDelete()) {
    private enum class Topic { FOLLOWS, SEARCHES, SWITCHED_OFF, START, OTHER }

    private class Event(val message: TsMessage, val action: NoticeAction?, val topic: Topic, val undo: Undoable? = null, val accuracyM: Float? = null, val start: StartNote? = null) {
        /** Was davon noch gilt, wenn die Navigation endet; null = nichts ([onGuidanceEnded]). */
        var afterGuidance: String? = message.text

        /** Stand lange genug da ([Expiry]); auch nach dem Drehen nicht noch einmal. */
        var over by mutableStateOf(false)
    }

    private var event by mutableStateOf<Event?>(null)

    /**
     * „ist ausgeblendet“ ([HiddenPoint]) steht, bis der Nutzer es schließt, einblendet oder es nicht mehr stimmt
     * ([onLibraryChanged]). Frisch gemeldet ist es zugleich das [event] und steht vorn. Danach, als [MapNotice.HIDDEN],
     * geht alles vor, was der Nutzer wissen oder tun muss; ist das weg, ist es wieder da.
     */
    private var hidden by mutableStateOf<Event?>(null)

    /** Zuletzt gezeigtes Gelöschtes; bleibt dasselbe Objekt, solange es dasselbe ist. */
    private var deletion: Event? = null

    /** Was jetzt als Ereignis zu melden ist: das jüngste, sonst Gelöschtes, denn dessen „Rückgängig“ läuft ab. */
    private val current: Event? get() = event?.takeUnless { it === hidden && it.over } ?: waitingDeletion()

    private var closed by mutableStateOf(emptySet<MapNotice>())
    private var closedGap by mutableStateOf<RecordingGap?>(null)

    /** „Aufzeichnen“ ging nicht, weil nur der ungefähre Standort erlaubt ist. */
    var recordNeedsPrecise by mutableStateOf(false)

    /** Meldung mit dem Knopf zu genau diesem Vorgang. */
    fun say(done: Undoable) {
        event = if (done is DeletedItem) null else undoEvent(done)
        if (done is HiddenPoint) hidden = event
    }

    private fun undoEvent(done: Undoable) =
        Event(TsMessage(MessageKinds.of(resources, done.message), done.message, resources.getString(done.action.label)), done.action, Topic.OTHER, done)

    private fun waitingDeletion(): Event? {
        val item = deletions.waiting.firstOrNull() ?: return null
        return deletion?.takeIf { it.undo === item } ?: undoEvent(item).also { deletion = it }
    }

    /**
     * Neues Ereignis; null räumt das letzte weg. [keepStanding]: Der Text der stehenden Meldung bleibt darüber stehen.
     * Den Knopf [action] nennt, wer meldet; am Text wird er nie erkannt. [whileGuided]: gilt nur, solange die Navigation läuft.
     */
    fun say(text: String?, keepStanding: Boolean = false, action: NoticeAction? = null, whileGuided: Boolean = false) {
        if (text == null) {
            event = null
            return
        }
        // Der Start-Hinweis geht mit seiner Route, „ausgeblendet“ kommt von selbst wieder.
        val before = event?.takeIf { keepStanding && it.topic != Topic.START && it !== hidden }
        event = event(MessageKinds.of(resources, text), joined(before?.message?.text, text), action).apply {
            afterGuidance = joined(before?.afterGuidance, text.takeUnless { whileGuided }).ifEmpty { null }
        }
    }

    private fun joined(vararg texts: String?) = texts.filterNotNull().joinToString("\n")

    /** Die Navigation ist zu Ende: Was nur für sie galt, geht weg; alles andere bleibt stehen. */
    private fun onGuidanceEnded() {
        val standing = event ?: return
        val left = standing.afterGuidance
        if (left == null) closeEvent(standing)
        else if (left != standing.message.text) event = event(standing.message.kind, left, standing.action)
    }

    /** Hört auf [guidance], bis der Aufrufer endet; gleich, ob Ankunft, „Navigation beenden“ oder Benachrichtigung sie beendet. */
    suspend fun followGuidance(guidance: Flow<NavState?>) {
        // Weg oder angekommen zählt als Ende; auch „Ziel erreicht“ schließen. Der Start nicht: Dann steht der Hinweis schon da.
        var before = GUIDANCE_NONE
        guidance.map { if (it == null) GUIDANCE_NONE else if (it.view.finished) GUIDANCE_ARRIVED else GUIDANCE_RUNNING }.distinctUntilChanged().collect { now ->
            if (now < before) onGuidanceEnded()
            before = now
        }
    }

    /** Jeder Tipp auf den Folgen-Knopf sagt, was er bewirkt hat. */
    fun sayFollow(tap: FollowTap) {
        when (tap) {
            FollowTap.ASK_PERMISSION -> Unit // Android fragt; danach meldet sich das Folgen
            FollowTap.STOP -> event = event(TsMessageKind.SUCCESS, resources.getString(R.string.shell_follow_off))
            FollowTap.FOLLOW -> event = event(TsMessageKind.SUCCESS, resources.getString(R.string.shell_follow_started), topic = Topic.FOLLOWS)
            FollowTap.SEARCH -> {
                closed = closed - MapNotice.SEARCHING
                event = event(TsMessageKind.INFO, resources.getString(R.string.location_searching), topic = Topic.SEARCHES)
            }
        }
    }

    /** Hinweis zum Start einer Route ([StartHint]); null räumt nur einen früheren Hinweis dieser Art weg. */
    fun sayStart(hint: StartNote?) {
        if (hint != null) event = Event(TsMessage(TsMessageKind.INFO, hint.text), action = null, Topic.START, start = hint)
        else if (event?.topic == Topic.START) event = null
    }

    /** Warum „Punkt hier“ gerade keinen Punkt speichert. */
    fun sayPointHere(answer: PointHere, accuracyM: Float? = null) {
        when (answer) {
            PointHere.ASK_PERMISSION, PointHere.SAVE -> Unit // Android fragt; der gespeicherte Punkt meldet sich selbst
            PointHere.SWITCHED_OFF -> event = event(
                TsMessageKind.INFO, resources.getString(R.string.fix2_point_location_off), NoticeAction.LOCATION_SETTINGS, Topic.SWITCHED_OFF,
            )
            PointHere.NEEDS_PRECISE -> say(resources.getString(R.string.quick_point_needs_precise), action = NoticeAction.APP_SETTINGS)
            PointHere.NO_FIX -> say(resources.getString(R.string.quick_point_no_fix))
            PointHere.TOO_INEXACT -> event = event(
                TsMessageKind.INFO, resources.getString(R.string.fix4_point_inexact, LocationShare.accuracy(accuracyM, "?")), NoticeAction.SAVE_ANYWAY,
                accuracyM = accuracyM,
            )
        }
    }

    private fun event(kind: TsMessageKind, text: String, action: NoticeAction? = null, topic: Topic = Topic.OTHER, accuracyM: Float? = null) =
        Event(TsMessage(kind, text, action?.let { resources.getString(it.label) }), action, topic, accuracyM = accuracyM)

    /** Folgen, Position oder Erlaubnis haben gewechselt: Was dadurch nicht mehr stimmt, geht weg. */
    fun onLocationChanged(follow: FollowState, fix: FixState, access: LocationAccess, locationOn: Boolean = true) {
        val outdated = when (event?.topic) {
            Topic.FOLLOWS -> follow != FollowState.FOLLOWING
            Topic.SEARCHES -> fix == FixState.FRESH || follow == FollowState.OFF
            Topic.SWITCHED_OFF -> locationOn
            else -> false
        }
        if (outdated) event = null
        if (access == LocationAccess.PRECISE) recordNeedsPrecise = false
    }

    /** Ordner oder Punkte haben gewechselt: „ist ausgeblendet“ geht weg, sobald es nicht mehr stimmt (eingeblendet, gelöscht, verschoben). */
    fun onLibraryChanged(folders: List<FolderEntity>, points: List<PointEntity>) {
        val about = hidden?.undo as? HiddenPoint ?: return
        val stillTrue = folders.any { it.id == about.folderId && !it.visible } && points.any { it.id == about.pointId && it.folderId == about.folderId }
        if (!stillTrue) leave(about)
    }

    fun active(conditions: NoticeConditions): Set<MapNotice> = buildSet {
        if (conditions.importing) add(MapNotice.IMPORTING)
        if (recordNeedsPrecise) add(MapNotice.RECORD_NEEDS_PRECISE)
        if (current != null) add(MapNotice.EVENT)
        if (conditions.notStarted != null) add(MapNotice.NOT_STARTED)
        if (conditions.gap != null && conditions.gap != closedGap) add(MapNotice.GAP)
        when (conditions.banner) {
            LocationBanner.EXPLAIN -> add(MapNotice.EXPLAIN)
            LocationBanner.DENIED -> add(MapNotice.DENIED)
            LocationBanner.OFF -> add(MapNotice.LOCATION_OFF)
            LocationBanner.NONE -> Unit
        }
        if (hidden != null && hidden !== current) add(MapNotice.HIDDEN)
        val searching = conditions.status == LocationStatus.SEARCHING
        if (searching && (conditions.follow == FollowState.SEARCHING || !conditions.running)) add(MapNotice.SEARCHING)
        if (conditions.status == LocationStatus.APPROXIMATE) add(MapNotice.APPROXIMATE)
    }

    /** Der Fortschritt steht nur da, wenn niemand etwas tun oder wissen muss; er läuft darunter weiter und kommt wieder. */
    fun pick(active: Set<MapNotice>): MapNotice? {
        val open = active - closed
        return open.filter { MapNotice.IMPORTING in open && goesBeforeProgress(it) }.minOrNull() ?: open.minOrNull()
    }

    private fun goesBeforeProgress(notice: MapNotice): Boolean = when (notice) {
        MapNotice.EVENT -> current?.let { it.action != null || it.message.kind == TsMessageKind.ERROR } == true
        MapNotice.RECORD_NEEDS_PRECISE, MapNotice.NOT_STARTED, MapNotice.EXPLAIN, MapNotice.DENIED, MapNotice.LOCATION_OFF,
        MapNotice.APPROXIMATE -> true
        MapNotice.IMPORTING, MapNotice.GAP, MapNotice.HIDDEN, MapNotice.SEARCHING -> false
    }

    /** Die sichtbare Meldung; sie bleibt dasselbe Objekt, solange sich an ihr nichts ändert. */
    @Composable
    fun shown(conditions: NoticeConditions): ShownNotice? {
        Expiry(event?.takeIf { it === hidden })
        val active = active(conditions)
        // Hinweise, deren Grund weg ist, dürfen beim nächsten Mal wieder erscheinen. Bei „Suche GPS“ zählt nur das fehlende
        // GPS: Folgen und Aufzeichnung sind nach dem Drehen kurz noch nicht bekannt.
        val reasons = if (conditions.status == LocationStatus.SEARCHING) active + MapNotice.SEARCHING else active
        LaunchedEffect(reasons) { closed = closed intersect reasons }
        val notice = pick(active) ?: return null
        if (notice == MapNotice.EVENT || notice == MapNotice.HIDDEN) {
            // Rückt „ausgeblendet“ nach seiner Zeit nach hinten und steht trotzdem noch da, bleibt es dasselbe Objekt: Der Knopf ruht nicht neu.
            val event = if (notice == MapNotice.EVENT) current else hidden
            return remember(event) { event?.let { ShownNotice(notice, it.message, it.action, undo = it.undo, source = it) } }
        }
        val action = when (notice) {
            MapNotice.RECORD_NEEDS_PRECISE, MapNotice.DENIED, MapNotice.APPROXIMATE -> NoticeAction.APP_SETTINGS
            MapNotice.EXPLAIN -> NoticeAction.ALLOW_LOCATION
            MapNotice.LOCATION_OFF -> NoticeAction.LOCATION_SETTINGS
            else -> null
        }
        // „Fortsetzen“ ergibt ohne laufende Aufzeichnung keinen Sinn, dort hilft „Aufzeichnen“.
        val remedy = conditions.notStarted?.action?.takeIf { notice == MapNotice.NOT_STARTED && it != ProblemAction.RESUME }
        val text = noticeText(notice, conditions)
        val label = if (remedy != null) stringResource(RecordingTexts.action(remedy)) else action?.let { stringResource(it.label) }
        val kind = if (notice == MapNotice.NOT_STARTED) TsMessageKind.ERROR else TsMessageKind.INFO
        return remember(notice, text, label) { ShownNotice(notice, TsMessage(kind, text, label), action, remedy) }
    }

    @Composable
    private fun noticeText(notice: MapNotice, conditions: NoticeConditions): String = when (notice) {
        MapNotice.IMPORTING -> stringResource(R.string.map_importing)
        MapNotice.RECORD_NEEDS_PRECISE -> stringResource(R.string.recording_needs_precise)
        MapNotice.EVENT -> current?.message?.text.orEmpty()
        MapNotice.NOT_STARTED -> conditions.notStarted?.let { stringResource(RecordingTexts.problem(it)) }.orEmpty()
        MapNotice.GAP -> conditions.gap?.let { gap ->
            val (from, to) = RecordingTexts.gapTimes(gap)
            stringResource(R.string.rec_gap, from, to)
        }.orEmpty()
        MapNotice.EXPLAIN -> stringResource(R.string.location_explain)
        MapNotice.DENIED -> stringResource(R.string.location_denied)
        MapNotice.LOCATION_OFF -> stringResource(R.string.rec_location_off_banner)
        MapNotice.HIDDEN -> hidden?.message?.text.orEmpty()
        MapNotice.SEARCHING -> stringResource(R.string.location_searching)
        MapNotice.APPROXIMATE -> stringResource(R.string.location_approximate)
    }

    /** Eine Bestätigung ohne Knopf stand lange genug da; das gilt auch, wenn sie dabei verdeckt war. */
    fun expire(shown: ShownNotice) {
        if (isStanding(shown)) event = null
    }

    /** „Schließen“ getippt. */
    fun close(shown: ShownNotice, conditions: NoticeConditions, effects: NoticeEffects) {
        if (!shown.takesTap()) return
        when (shown.notice) {
            MapNotice.EVENT, MapNotice.HIDDEN -> {
                closeEvent(shown.source)
                shown.undo?.let(effects.forgetUndo)
            }
            MapNotice.RECORD_NEEDS_PRECISE -> recordNeedsPrecise = false
            MapNotice.NOT_STARTED -> effects.clearNotStarted()
            MapNotice.GAP -> closedGap = conditions.gap
            MapNotice.EXPLAIN, MapNotice.DENIED, MapNotice.LOCATION_OFF -> effects.dismissBanner()
            MapNotice.IMPORTING, MapNotice.SEARCHING, MapNotice.APPROXIMATE -> closed = closed + shown.notice
        }
    }

    /** „Schließen“ an einem Ereignis, gleich auf welchem Bildschirm; steht inzwischen ein anderes da, passiert nichts. */
    internal fun closeEvent(source: Any?) {
        if (source != null && hidden === source) hidden = null
        val closing = event?.takeIf { it === source } ?: return
        // Wer „Suche GPS“ schließt, will nicht denselben Satz gleich als Hinweis sehen.
        if (closing.topic == Topic.SEARCHES) closed = closed + MapNotice.SEARCHING
        closing.start?.closed = true
        event = null
    }

    /** Der Knopf der Meldung. Standort-Hinweise bleiben, bis der Standort erlaubt bzw. eingeschaltet ist. */
    fun act(shown: ShownNotice, conditions: NoticeConditions, effects: NoticeEffects) {
        if (!shown.takesTap()) return
        if (shown.undo != null) return undo(shown, effects.undo)
        if (shown.notice !in STAY_AFTER_ACTION) close(shown, conditions, effects)
        shown.problemAction?.let(effects.problem)
        when (shown.action) {
            NoticeAction.ALLOW_LOCATION -> effects.allowLocation()
            NoticeAction.APP_SETTINGS -> effects.openAppSettings()
            NoticeAction.LOCATION_SETTINGS -> effects.openLocationSettings()
            NoticeAction.SAVE_ANYWAY -> effects.savePointAnyway((shown.source as? Event)?.accuracyM)
            NoticeAction.UNDO, NoticeAction.SHOW_FOLDER, null -> Unit // haben ihren Vorgang, siehe oben
        }
    }

    private fun isStanding(shown: ShownNotice) = event != null && event === shown.source

    /** Knopf der sichtbaren Meldung zu ihrem Vorgang, auf der Karte wie in der Bibliothek; [takeBack] führt ihn aus. */
    fun undo(shown: Shown?, takeBack: (Undoable) -> Unit) {
        val done = shown?.takeIf { it.takesTap() }?.undo ?: return
        leave(done)
        takeBack(done)
    }

    /** „Rückgängig“ getippt oder Frist vorbei: Die Meldung zu [done] geht weg. Gelöschtes meldet sich, bis es nicht mehr wartet. */
    fun leave(done: Undoable) {
        if (event?.undo === done) event = null
        if (hidden?.undo === done) hidden = null
    }

    @Composable
    private fun Expiry(latest: Event?) = LaunchedEffect(latest) {
        if (latest == null) return@LaunchedEffect
        delay(SUCCESS_MESSAGE_MS)
        latest.over = true
    }

    /**
     * Für Bibliothek, Suche und Parkplatz: Dort steht jedes Ereignis nur eine Weile, danach Gelöschtes, dann „ausgeblendet“.
     * [aboveTheMap]: Seite über der Karte ([FindFrame]); „Rückgängig“ mit seiner Frist wartet dort, bis die Karte oder die Bibliothek zu sehen ist.
     */
    @Composable
    fun recent(aboveTheMap: Boolean = false): RecentMessage? {
        Expiry(event)
        val shown = listOfNotNull(event?.takeUnless { it.over }, waitingDeletion(), hidden)
            .firstOrNull { !aboveTheMap || it.undo == null || it.undo is HiddenPoint }
        return remember(shown) { shown?.let { RecentMessage(it.message.text, it.undo, source = it) } }
    }

    private companion object {
        val STAY_AFTER_ACTION = setOf(MapNotice.EXPLAIN, MapNotice.DENIED, MapNotice.LOCATION_OFF)
    }
}

/**
 * Wo eine Meldung auf dem Bildschirm steht. Wer sie zeigt, setzt [messagePlace] an sie oder an die Fläche, in der sie fest
 * sitzt; ohne Platz wird kein Knopf frei.
 */
internal class MessagePlace(private val minShiftPx: Int) {
    /** Platz, seit dem die Sekunde läuft. */
    var since by mutableStateOf<Rect?>(null)
        private set

    /** Meldung, deren Knöpfe an diesem Platz gerade frei sind; setzt nur [MessageTouch]. */
    var free: Shown? = null

    fun moved(to: LayoutCoordinates) {
        val now = Rect(to.positionInWindow(), to.size.toSize())
        if (since?.isNear(now) == true) return
        // Sofort, nicht erst beim nächsten Zeichnen: Ein schon wartender zweiter Tipp käme sonst vorher an.
        free?.ready = false
        since = now
    }

    private fun Rect.isNear(other: Rect) =
        listOf(left - other.left, top - other.top, right - other.right, bottom - other.bottom).all { abs(it) < minShiftPx }
}

/**
 * Kleinste Lageänderung, die zählt. So weit darf ein Finger auch nach Androids eigenem Maß wandern, ohne dass aus dem
 * Tippen ein Schieben wird (`ViewConfiguration`, touch slop 8 dp); ein 48 dp hoher Knopf bleibt dabei unter dem Finger.
 * Gemessen wird ab dem Beginn der Sekunde, viele kleine Schritte zählen also zusammen.
 */
private val MIN_SHIFT = 8.dp

@Composable
internal fun rememberMessagePlace(): MessagePlace {
    val density = LocalDensity.current
    return remember(density) { MessagePlace(with(density) { MIN_SHIFT.roundToPx() }) }
}

internal fun Modifier.messagePlace(place: MessagePlace) = onGloballyPositioned(place::moved)

/**
 * Die eine Stelle, an der eine Meldung antippbar wird und an der die Frist für Gelöschtes läuft. Antippbar heißt: Sie steht
 * unverdeckt da ([uncovered]), ihr Fenster hat den Fokus (Dialoge, Menüs und andere Apps nehmen ihn) und sie bleibt an
 * ihrem [place]. Fehlt eins davon, ist kein Knopf frei. Danach ruhen die Knöpfe wieder [TAP_PAUSE_MS] lang, und erst dann beginnt die Frist von vorn.
 * Ein Tipp auf einen ruhenden Knopf startet die Sekunde neu ([Shown.takesTap]): Wer auf derselben Stelle weitertippt, trifft ihn nie.
 * Eine laufende Frist berührt das nicht, denn sie läuft nur, solange die Knöpfe frei sind.
 * War „Rückgängig“ an Gelöschtem so lange am Stück anzutippen, ruft das [onUndoOver].
 */
@Composable
internal fun MessageTouch(shown: Shown?, place: MessagePlace, uncovered: Boolean, onUndoOver: (Undoable) -> Unit) {
    // Context7: Compose UI — WindowInfo.isWindowFocused ist beobachtbar und false, solange ein Dialog-Fenster davor liegt.
    val touchable = uncovered && LocalWindowInfo.current.isWindowFocused
    val accessibility = LocalAccessibilityManager.current
    val undoOver by rememberUpdatedState(onUndoOver)
    val since = place.since
    LaunchedEffect(shown, touchable, place, since, shown?.refused) {
        if (shown == null || !touchable || since == null) return@LaunchedEffect
        try {
            delay(TAP_PAUSE_MS)
            place.free = shown
            shown.ready = true
            val deleted = shown.undo as? DeletedItem ?: awaitCancellation()
            // Mit Vorleser länger, wie bei TsMessageBar.
            delay(accessibility?.calculateRecommendedTimeoutMillis(SUCCESS_MESSAGE_MS, containsIcons = true, containsText = true, containsControls = true)
                ?: SUCCESS_MESSAGE_MS)
            undoOver(deleted)
            awaitCancellation()
        } finally {
            if (place.free === shown) place.free = null
            shown.ready = false
        }
    }
}

/**
 * Art eines Ereignisses am Text erkennen: Bibliothek, Kartenverwaltung und Navigation melden nur Text. Was hier nicht
 * steht, ist eine Bestätigung und verschwindet nach 10 Sekunden.
 */
internal object MessageKinds {
    private val ERRORS = listOf(
        R.string.share_failed, R.string.track_gone, R.string.pointplace_gone, R.string.maps_part_delete_failed, R.string.set_map_delete_failed,
        R.string.maps_get_no_browser, R.string.map_import_failed, R.string.map_import_raster, R.string.map_import_unsupported,
        R.string.map_import_read_failed, R.string.map_import_no_space, R.string.map_import_too_large, R.string.map_import_broken_zip,
        R.string.map_import_no_map_in_zip, R.string.map_import_unsafe_zip, R.string.view_style_broken, R.string.lib_change_failed,
    )
    private val HINTS = listOf(
        R.string.map_import_busy, R.string.set_import_cancelled, R.string.set_import_cancelled_partial,
        R.string.maps_oam_added_partial, R.string.maps_oam_added_partial_no_space, R.string.quick_point_needs_precise,
        R.string.quick_point_no_fix, R.string.nav_tap_again, R.string.nav_needs_precise, R.string.nav_track_too_short,
        R.string.first_notify_refused, R.string.view_style_no_memory, R.string.shell_blocked_navigating,
        R.string.undo_point_changed, R.string.match_no_data, R.string.match_different_way, R.string.match_not_computed,
    )

    fun of(resources: Resources, text: String): TsMessageKind = when {
        ERRORS.any { matches(resources.getString(it), text) } -> TsMessageKind.ERROR
        HINTS.any { matches(resources.getString(it), text) } -> TsMessageKind.INFO
        else -> TsMessageKind.SUCCESS
    }

    /** [template] darf einen Platzhalter haben („Karte … ließ sich nicht löschen“). */
    private fun matches(template: String, text: String): Boolean {
        val before = template.substringBefore(PLACEHOLDER)
        val after = template.substringAfter(PLACEHOLDER, missingDelimiterValue = "")
        return if (PLACEHOLDER !in template) template == text
        else text.length >= before.length + after.length && text.startsWith(before) && text.endsWith(after)
    }

    private const val PLACEHOLDER = "%1\$s"
}

private const val GUIDANCE_NONE = 0
private const val GUIDANCE_ARRIVED = 1
private const val GUIDANCE_RUNNING = 2

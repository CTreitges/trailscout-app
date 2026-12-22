package de.ctreitges.locuscraft.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationBanner
import de.ctreitges.locuscraft.location.LocationStatus
import de.ctreitges.locuscraft.recording.ProblemAction
import de.ctreitges.locuscraft.recording.RecordingGap
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.recording.RecordingTexts
import de.ctreitges.locuscraft.ui.components.SUCCESS_MESSAGE_MS
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageKind
import de.ctreitges.locuscraft.ui.library.DeletedItem
import de.ctreitges.locuscraft.ui.library.TAP_PAUSE_MS
import de.ctreitges.locuscraft.ui.library.UndoDelete
import de.ctreitges.locuscraft.ui.library.Undoable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

/** Was auf der Karte gemeldet werden kann, in der Reihenfolge des Vorrangs (map-screen.md §2.6). */
enum class MapNotice { IMPORTING, RECORD_NEEDS_PRECISE, EVENT, NOT_STARTED, GAP, EXPLAIN, DENIED, LOCATION_OFF, SEARCHING, APPROXIMATE }

/** Der eine Knopf neben „Schließen“. */
enum class NoticeAction(@param:StringRes val label: Int) {
    UNDO(R.string.quick_point_undo),
    ALLOW_LOCATION(R.string.location_continue),
    APP_SETTINGS(R.string.location_open_settings),
    LOCATION_SETTINGS(R.string.rec_action_location_on),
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
 * Eine Meldung, solange sie ansteht. Ihre Knöpfe nehmen erst [TAP_PAUSE_MS], nachdem sie zu sehen ist, Tipps an ([ready],
 * setzt nur [MessageTouch]), gleich, was vorher da stand: Ein zweiter Tipp auf die alte Meldung oder auf den Bildschirm
 * darüber trifft nie den Knopf der neuen. Darum bei jedem Erscheinen ein neues Objekt.
 */
sealed class Shown {
    /** Der Vorgang, den „Rückgängig“ an dieser Meldung zurücknimmt. */
    abstract val undo: Undoable?
    var ready by mutableStateOf(false)
        internal set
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

/** Meldung in der Bibliothek: Text, bei „Rückgängig“ mit dem Vorgang. */
class RecentMessage(val text: String, override val undo: Undoable? = null) : Shown()

/** Was Schließen und Knopf außerhalb der Meldungen bewirken (Activity). */
class NoticeEffects(
    val undo: (Undoable) -> Unit = {},
    /** „Rückgängig“ ist vorbei: lange genug gezeigt oder geschlossen. */
    val forgetUndo: (Undoable) -> Unit = {},
    val allowLocation: () -> Unit = {},
    val openAppSettings: () -> Unit = {},
    val openLocationSettings: () -> Unit = {},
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
    private enum class Topic { FOLLOWS, SEARCHES, OTHER }

    private class Event(val message: TsMessage, val action: NoticeAction?, val topic: Topic, val undo: Undoable? = null)

    private var event by mutableStateOf<Event?>(null)

    /** Zuletzt gezeigtes Gelöschtes; bleibt dasselbe Objekt, solange es dasselbe ist. */
    private var deletion: Event? = null

    /** Was jetzt zu melden ist: das jüngste Ereignis, sonst wartendes Gelöschtes. */
    private val current: Event? get() = event ?: waitingDeletion()

    private var closed by mutableStateOf(emptySet<MapNotice>())
    private var closedGap by mutableStateOf<RecordingGap?>(null)

    /** „Aufzeichnen“ ging nicht, weil nur der ungefähre Standort erlaubt ist. */
    var recordNeedsPrecise by mutableStateOf(false)

    /** Jüngstes Ereignis, für den Neuaufbau beim Kartenwechsel. Gelöschtes meldet sich danach von selbst wieder. */
    val latest: TsMessage? get() = event?.message

    /** Knopf dazu; „Rückgängig“ gehört zu einem Vorgang und übersteht den Neuaufbau nicht als bloßer Knopf. */
    val latestAction: NoticeAction? get() = event?.takeIf { it.undo == null }?.action

    /** Meldung mit „Rückgängig“ zu genau diesem Vorgang. */
    fun say(done: Undoable) {
        event = if (done is DeletedItem) null else undoEvent(done)
    }

    private fun undoEvent(done: Undoable) =
        Event(TsMessage(TsMessageKind.SUCCESS, done.message, resources.getString(NoticeAction.UNDO.label)), NoticeAction.UNDO, Topic.OTHER, done)

    private fun waitingDeletion(): Event? {
        val item = deletions.waiting.firstOrNull() ?: return null
        return deletion?.takeIf { it.undo === item } ?: undoEvent(item).also { deletion = it }
    }

    /**
     * Neues Ereignis; null räumt das letzte weg. [keepStanding]: Der Text der stehenden Meldung bleibt darüber stehen.
     * Den Knopf [action] nennt, wer meldet; am Text wird er nie erkannt.
     */
    fun say(text: String?, keepStanding: Boolean = false, action: NoticeAction? = null) {
        if (text == null) {
            event = null
            return
        }
        val before = event?.message?.text?.takeIf { keepStanding }
        event = event(MessageKinds.of(resources, text), listOfNotNull(before, text).joinToString("\n"), action)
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

    private fun event(kind: TsMessageKind, text: String, action: NoticeAction? = null, topic: Topic = Topic.OTHER) =
        Event(TsMessage(kind, text, action?.let { resources.getString(it.label) }), action, topic)

    /** Folgen, Position oder Erlaubnis haben gewechselt: Was dadurch nicht mehr stimmt, geht weg. */
    fun onLocationChanged(follow: FollowState, fix: FixState, access: LocationAccess) {
        val outdated = when (event?.topic) {
            Topic.FOLLOWS -> follow != FollowState.FOLLOWING
            Topic.SEARCHES -> fix == FixState.FRESH || follow == FollowState.OFF
            else -> false
        }
        if (outdated) event = null
        if (access == LocationAccess.PRECISE) recordNeedsPrecise = false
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
        val searching = conditions.status == LocationStatus.SEARCHING
        if (searching && (conditions.follow == FollowState.SEARCHING || !conditions.running)) add(MapNotice.SEARCHING)
        if (conditions.status == LocationStatus.APPROXIMATE) add(MapNotice.APPROXIMATE)
    }

    fun pick(active: Set<MapNotice>): MapNotice? = (active - closed).minOrNull()

    /** Die sichtbare Meldung; sie bleibt dasselbe Objekt, solange sich an ihr nichts ändert. */
    @Composable
    fun shown(conditions: NoticeConditions): ShownNotice? {
        val active = active(conditions)
        // Hinweise, deren Grund weg ist, dürfen beim nächsten Mal wieder erscheinen.
        LaunchedEffect(active) { closed = closed intersect active }
        val notice = pick(active) ?: return null
        val current = current
        if (notice == MapNotice.EVENT) return remember(current) { current?.let { ShownNotice(notice, it.message, it.action, undo = it.undo, source = it) } }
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
        MapNotice.SEARCHING -> stringResource(R.string.location_searching)
        MapNotice.APPROXIMATE -> stringResource(R.string.location_approximate)
    }

    /** Eine Bestätigung ohne Knopf stand lange genug da; das gilt auch, wenn sie dabei verdeckt war. */
    fun expire(shown: ShownNotice) {
        if (isStanding(shown)) event = null
    }

    /** „Schließen“ getippt. */
    fun close(shown: ShownNotice, conditions: NoticeConditions, effects: NoticeEffects) {
        if (!shown.ready) return
        when (shown.notice) {
            MapNotice.EVENT -> {
                // Wer „Suche GPS“ schließt, will nicht denselben Satz gleich als Hinweis sehen.
                if (isStanding(shown) && event?.topic == Topic.SEARCHES) closed = closed + MapNotice.SEARCHING
                if (isStanding(shown)) event = null
                shown.undo?.let(effects.forgetUndo)
            }
            MapNotice.RECORD_NEEDS_PRECISE -> recordNeedsPrecise = false
            MapNotice.NOT_STARTED -> effects.clearNotStarted()
            MapNotice.GAP -> closedGap = conditions.gap
            MapNotice.EXPLAIN, MapNotice.DENIED, MapNotice.LOCATION_OFF -> effects.dismissBanner()
            MapNotice.IMPORTING, MapNotice.SEARCHING, MapNotice.APPROXIMATE -> closed = closed + shown.notice
        }
    }

    /** Der Knopf der Meldung. Standort-Hinweise bleiben, bis der Standort erlaubt bzw. eingeschaltet ist. */
    fun act(shown: ShownNotice, conditions: NoticeConditions, effects: NoticeEffects) {
        if (!shown.ready) return
        if (shown.undo != null) return undo(shown, effects.undo)
        if (shown.notice !in STAY_AFTER_ACTION) close(shown, conditions, effects)
        shown.problemAction?.let(effects.problem)
        when (shown.action) {
            NoticeAction.ALLOW_LOCATION -> effects.allowLocation()
            NoticeAction.APP_SETTINGS -> effects.openAppSettings()
            NoticeAction.LOCATION_SETTINGS -> effects.openLocationSettings()
            NoticeAction.UNDO, null -> Unit
        }
    }

    private fun isStanding(shown: ShownNotice) = event != null && event === shown.source

    /** „Rückgängig“ an der sichtbaren Meldung, auf der Karte wie in der Bibliothek; [takeBack] nimmt den Vorgang zurück. */
    fun undo(shown: Shown?, takeBack: (Undoable) -> Unit) {
        val done = shown?.takeIf { it.ready }?.undo ?: return
        leave(done)
        takeBack(done)
    }

    /** „Rückgängig“ getippt oder Frist vorbei: Die Meldung zu [done] geht weg. Gelöschtes meldet sich, bis es nicht mehr wartet. */
    fun leave(done: Undoable) {
        if (event?.undo === done) event = null
    }

    /** Für die Bibliothek: dort ohne „Schließen“, darum steht ein Ereignis nur eine Weile, danach wartendes Gelöschtes. */
    @Composable
    fun recent(): RecentMessage? {
        val latest = event
        var expired by remember(latest) { mutableStateOf(false) }
        LaunchedEffect(latest) {
            if (latest == null) return@LaunchedEffect
            delay(SUCCESS_MESSAGE_MS)
            expired = true
        }
        val shown = latest?.takeUnless { expired } ?: waitingDeletion()
        return remember(shown) { shown?.let { RecentMessage(it.message.text, it.undo) } }
    }

    private companion object {
        val STAY_AFTER_ACTION = setOf(MapNotice.EXPLAIN, MapNotice.DENIED, MapNotice.LOCATION_OFF)
    }
}

/**
 * Die eine Stelle, an der eine Meldung antippbar wird und an der die Frist für Gelöschtes läuft. Antippbar heißt: Sie steht
 * unverdeckt da ([uncovered]) und ihr Fenster hat den Fokus; Dialoge, Menüs und andere Apps nehmen ihn. Fehlt eins davon,
 * ist kein Knopf frei. Danach ruhen die Knöpfe wieder [TAP_PAUSE_MS] lang, und erst dann beginnt die Frist von vorn.
 * War „Rückgängig“ an Gelöschtem so lange am Stück anzutippen, ruft das [onUndoOver].
 */
@Composable
internal fun MessageTouch(shown: Shown?, uncovered: Boolean, onUndoOver: (Undoable) -> Unit) {
    // Context7: Compose UI — WindowInfo.isWindowFocused ist beobachtbar und false, solange ein Dialog-Fenster davor liegt.
    val touchable = uncovered && LocalWindowInfo.current.isWindowFocused
    val accessibility = LocalAccessibilityManager.current
    val undoOver by rememberUpdatedState(onUndoOver)
    LaunchedEffect(shown, touchable) {
        if (shown == null || !touchable) return@LaunchedEffect
        try {
            delay(TAP_PAUSE_MS)
            shown.ready = true
            val deleted = shown.undo as? DeletedItem ?: awaitCancellation()
            // Mit Vorleser länger, wie bei TsMessageBar.
            delay(accessibility?.calculateRecommendedTimeoutMillis(SUCCESS_MESSAGE_MS, containsIcons = true, containsText = true, containsControls = true)
                ?: SUCCESS_MESSAGE_MS)
            undoOver(deleted)
            awaitCancellation()
        } finally {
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
        R.string.share_failed, R.string.track_gone, R.string.maps_part_delete_failed, R.string.set_map_delete_failed,
        R.string.maps_get_no_browser, R.string.map_import_failed, R.string.map_import_raster, R.string.map_import_unsupported,
        R.string.map_import_read_failed, R.string.map_import_no_space, R.string.map_import_too_large, R.string.map_import_broken_zip,
        R.string.map_import_no_map_in_zip, R.string.map_import_unsafe_zip, R.string.view_style_broken,
    )
    private val HINTS = listOf(
        R.string.map_import_busy, R.string.set_import_cancelled, R.string.set_import_cancelled_partial,
        R.string.maps_oam_added_partial, R.string.maps_oam_added_partial_no_space, R.string.quick_point_needs_precise,
        R.string.quick_point_no_fix, R.string.nav_tap_again, R.string.nav_needs_precise, R.string.nav_track_too_short,
        R.string.first_notify_refused, R.string.view_style_no_memory,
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

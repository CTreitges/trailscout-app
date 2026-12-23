package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.routing.files.DownloadOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class QueuePhase {
    /** Nichts zu laden. */
    IDLE,

    /** [QueueState.part] lädt; den Fortschritt zeigen `RoutingData.progress` und `ElevationData.progress`. */
    LOADING,

    /** Planer, Rundtour oder Einstellungen laden gerade: „Lädt schon für die Route.“ */
    WAITS_FOR_OTHER,

    /** „Wartet auf WLAN“, Knopf „Trotzdem laden“ ([AreaDownloads.loadAnyway]). */
    WAITS_FOR_WIFI,

    /**
     * Was offen ist, darf in jedem Netz laden, aber es gibt gerade keins, oder Android sperrt es für die App (Bildschirm aus,
     * Stromsparen). Es geht allein weiter; „Trotzdem laden“ hilft hier nicht.
     */
    WAITS_FOR_INTERNET,

    /** Nach einem Fehler oder einem Neustart der App: Es geht erst mit einem Tipp weiter ([AreaDownloads.again]). */
    STOPPED,
}

/**
 * Stand der Schlange. [open] = was noch fehlt, das laufende Teil eingeschlossen; [anyNetwork] = die Teile davon, die auch
 * mobil laden dürfen. [part] lädt gerade oder ist gescheitert; [failure] fehlt nach einem Neustart.
 */
data class QueueState(
    val phase: QueuePhase = QueuePhase.IDLE,
    val open: List<LoadPart> = emptyList(),
    val anyNetwork: Set<LoadPart> = emptySet(),
    val part: LoadPart? = null,
    val failure: LoadFailure? = null,
) {
    /** Dann steht im Blatt „Abbrechen“ statt „Alles laden“. */
    val isRunning: Boolean get() = phase != QueuePhase.IDLE && phase != QueuePhase.STOPPED
}

/** Antwort auf einen Tipp. Außer bei [Started] ändert sich nichts. */
sealed interface StartResult {
    data object Started : StartResult

    /** Es ist schon alles da; ein alter Fehler dazu ist damit erledigt. */
    data object NothingToDo : StartResult
    data object NoInternet : StartResult

    /** „Zu wenig Platz: 4,0 GB nötig, 2,1 GB frei.“ [fitsWithoutMap] = „Ohne die Karte laden“ geht. Für die Anzeige [neededBytes] aufrunden. */
    data class NoSpace(val neededBytes: Long, val freeBytes: Long, val fitsWithoutMap: Boolean) : StartResult

    /** „Du bist nicht im WLAN. Das Laden kann Geld kosten.“ Bei „Trotzdem laden“ denselben Aufruf mit `anyway = true`. */
    data class AskMobile(val size: LoadSize) : StartResult
}

/**
 * Die Schlange hinter „Daten für diese Gegend“, eine je App-Prozess (`docs/design/data-and-guides.md` A.4). Sie lädt ein
 * Teil nach dem anderen, wartet auf Downloads anderer und merkt sich in [planFile], was noch fehlt. Von selbst startet
 * sie nie: nur nach einem Tipp ([start], [again]) oder von außen ([resume]).
 *
 * Netz: Was im WLAN angetippt wurde, lädt nur im WLAN. Fällt es weg, wartet die Schlange und macht im WLAN allein weiter.
 * Android meldet den Wechsel oft erst kurz nach dem Abriss, darum gilt ein Abriss erst nach [settleMs] als Fehler. Geht
 * dasselbe Teil zu oft mit dem Netz verloren, hält sie an: Jeder Versuch lädt von vorn.
 *
 * Eine Quelle für den Netz-Stand: Solange die Schlange läuft, gilt nur, was [AreaNetwork.changes] zuletzt gemeldet hat.
 * [AreaNetwork.now] beantwortet den Tipp und bremst höchstens ([beforeNextPart]). Bei gesperrtem Netz können sich beide
 * widersprechen; wer sie vergleicht, hält das für einen Netzwechsel und lädt im Kreis.
 *
 * Alle Aufrufe vom Haupt-Thread, auf dem auch [scope] läuft.
 */
class AreaDownloads(
    private val scope: CoroutineScope,
    private val loaders: Map<PartKind, PartLoader>,
    private val network: AreaNetwork,
    private val planFile: LoadPlanFile,
    private val freeBytes: () -> Long,
    private val settleMs: Long = 5_000,
) {
    /** Ohne Karten-Loader (bis MAP-DOWNLOAD) nimmt [start] keine Karte an; für [AreaData.loadAll] und [AreaData.closing]. */
    val canLoadMaps: Boolean = PartKind.MAP in loaders

    private val current = MutableStateFlow(savedPlan())
    val state: StateFlow<QueueState> = current.asStateFlow()

    private val missingOnServer = MutableStateFlow(emptySet<String>())

    /** Gebiete, die der Server nicht hat (404), für [AreaData.read]. Gilt bis zum Neustart, falls der Server sich nur geirrt hat. */
    val unavailable: StateFlow<Set<String>> = missingOnServer.asStateFlow()

    private var job: Job? = null

    /** Verlorene Versuche je Teil und Netz seit dem letzten Tipp. */
    private val losses = mutableMapOf<Pair<LoadPart, NetworkKind>, Int>()

    /** Ein Tipp auf „Laden“: Läuft die Schlange schon, kommt [plan] dazu, sonst ersetzt er einen liegen gebliebenen Rest. */
    fun start(plan: LoadPlan, anyway: Boolean = false): StartResult {
        require(plan.map == null || canLoadMaps) { "Karten lädt die App noch nicht selbst" }
        return begin(if (state.value.isRunning) state.value else QueueState(), plan.parts(), anyway)
    }

    /** Ein Tipp auf „Noch einmal“: alles, was nach einem Fehler oder Neustart noch fehlt. */
    fun again(anyway: Boolean = false): StartResult = begin(state.value, state.value.open, anyway)

    /** „Trotzdem laden“ bei „Wartet auf WLAN“: Alles Offene lädt ab jetzt in jedem Netz. */
    fun loadAnyway() {
        if (state.value.isRunning) show(state.value.run { copy(anyNetwork = open.toSet()) })
    }

    /**
     * Von außen und ohne Tipp, später der Karten-Job: macht mit dem gespeicherten Plan und seiner Netz-Regel weiter. Verlorene
     * Versuche zählen dabei weiter; nach zu vielen hält die Schlange gleich wieder an, dann hilft nur [again].
     */
    fun resume(): StartResult {
        val before = state.value
        if (before.isRunning) return StartResult.Started
        val open = before.open.filterNot(::isHere)
        if (open.isEmpty()) {
            show(QueueState())
            return StartResult.NothingToDo
        }
        return noSpaceFor(open) ?: run(before.copy(open = open), network.now())
    }

    /** „Abbrechen“: beendet nur die eigene Schlange. Fertige Teile bleiben, das halbe wird verworfen. */
    fun cancel() {
        job?.cancel()
        loaders.values.forEach { it.cancelOwn() }
        show(QueueState())
    }

    private fun begin(before: QueueState, wanted: List<LoadPart>, anyway: Boolean): StartResult {
        val chosen = wanted.filterNot(::isHere)
        if (chosen.isEmpty()) {
            if (!state.value.isRunning && state.value.open.all(::isHere)) show(QueueState()) // sonst bliebe der alte Fehler stehen
            return StartResult.NothingToDo
        }
        val kind = network.now()
        if (kind == NetworkKind.NONE) return StartResult.NoInternet
        val open = (before.open.filterNot(::isHere) + chosen).distinct().sortedBy { it.kind }
        noSpaceFor(open)?.let { return it }
        val onMobile = before.anyNetwork.filterNot(::isHere).toSet() + chosen
        if (kind == NetworkKind.METERED && !anyway && onMobile.size().maxBytes > ASK_FROM_BYTES) return StartResult.AskMobile(onMobile.size())
        if (!before.isRunning) losses.clear()
        return run(before.copy(open = open, anyNetwork = if (kind == NetworkKind.METERED || anyway) onMobile else before.anyNetwork), kind)
    }

    /** Läuft die Schlange schon, liest sie [next] beim nächsten Teil. */
    private fun run(next: QueueState, kind: NetworkKind): StartResult {
        if (next.isRunning) {
            show(next)
        } else {
            show(step(next, kind))
            job = scope.launch {
                work(network.changes.stateIn(this)) // eine Anmeldung für den ganzen Lauf
                coroutineContext.cancelChildren()
            }
        }
        return StartResult.Started
    }

    private suspend fun work(net: StateFlow<NetworkKind>) {
        while (true) {
            val told = net.value
            val kind = beforeNextPart(told)
            val next = step(state.value, kind)
            show(next)
            when (next.phase) {
                QueuePhase.WAITS_FOR_WIFI, QueuePhase.WAITS_FOR_INTERNET -> withTimeoutOrNull(if (kind == told) Long.MAX_VALUE else settleMs) {
                    combine(state, net) { queue, now ->
                        queue.open.any { queue.mayLoad(it, if (now == told) kind else now) } || queue.waiting() != next.phase
                    }.first { it }
                }
                QueuePhase.WAITS_FOR_OTHER -> awaitFree()
                // Belegt heißt hier: Ein eben abgebrochenes eigenes Teil ist noch nicht ganz zu Ende.
                QueuePhase.LOADING -> if (loaders.values.all { it.owner.value == null }) load(next.part!!, net) else awaitFree()
                QueuePhase.IDLE, QueuePhase.STOPPED -> return
            }
            if (!state.value.isRunning) return
        }
    }

    /**
     * Nimmt Android die Anmeldung nicht an, kommt der Wechsel vom WLAN zu mobil zu spät in [AreaNetwork.changes] an; darum einmal
     * nachfragen. Nur dieser Widerspruch zählt: Eine Sperre meldet allein [AreaNetwork.changes].
     */
    private fun beforeNextPart(told: NetworkKind) =
        if (told == NetworkKind.UNMETERED && network.now() == NetworkKind.METERED) NetworkKind.METERED else told

    /** Was jetzt dran ist. */
    private fun step(queue: QueueState, kind: NetworkKind): QueueState {
        val open = queue.open.filterNot(::isHere)
        if (open.isEmpty()) return QueueState()
        val part = open.firstOrNull { queue.mayLoad(it, kind) }
        val phase = when {
            part == null -> queue.copy(open = open).waiting()
            loaders.values.any { it.owner.value.let { owner -> owner != null && owner != DownloadOwner.AREA } } -> QueuePhase.WAITS_FOR_OTHER
            else -> QueuePhase.LOADING
        }
        return QueueState(phase, open, queue.anyNetwork.intersect(open.toSet()), part.takeIf { phase == QueuePhase.LOADING })
    }

    private suspend fun awaitFree() = loaders.values.forEach { loader -> loader.owner.first { it == null } }

    private suspend fun load(part: LoadPart, net: StateFlow<NetworkKind>) {
        val loader = loaders.getValue(part.kind)
        val before = net.value
        if (isLostTooOften(part, before)) return stop(part, LoadFailure.Interrupted)
        var netLost = false
        val result = coroutineScope {
            val watch = launch {
                combine(state, net) { queue, kind -> queue.mayLoad(part, kind) }.first { !it }
                netLost = true
                loader.cancelOwn()
            }
            (if (netLost) PartResult.Cancelled else loader.load(part.name)).also { watch.cancel() }
        }
        when (result) {
            PartResult.Done -> finished(part)
            PartResult.NotAvailable -> if (part.kind == PartKind.MAP) stop(part, LoadFailure.MapGone) else {
                missingOnServer.value += part.name
                finished(part)
            }
            // „Abbrechen“ neben dem Fortschritt in Planer oder Einstellungen: Der Nutzer meint das Laden, nicht nur dieses Teil.
            PartResult.Cancelled -> if (netLost) lost(part, before) else cancel()
            is PartResult.Failed ->
                if (netLost || (result.failure.isConnection && net.leaves(before))) lost(part, before) else stop(part, reason(result.failure))
        }
    }

    /** Ein begonnener Versuch ging mit dem Netz verloren. Die Schlange beginnt das Teil von vorn, aber nicht beliebig oft. */
    private fun lost(part: LoadPart, kind: NetworkKind) {
        losses.merge(part to kind, 1, Int::plus)
        if (isLostTooOften(part, kind)) stop(part, LoadFailure.Interrupted)
    }

    private fun isLostTooOften(part: LoadPart, kind: NetworkKind) =
        (losses[part to kind] ?: 0) >= if (kind == NetworkKind.UNMETERED) MAX_LOSSES_WIFI else MAX_LOSSES_MOBILE

    private fun finished(part: LoadPart) = show(state.value.run { copy(open = open - part, anyNetwork = anyNetwork - part, part = null) })

    private fun stop(part: LoadPart, failure: LoadFailure) = show(state.value.copy(phase = QueuePhase.STOPPED, part = part, failure = failure))

    private val LoadFailure.isConnection get() = this == LoadFailure.ServerSilent || this == LoadFailure.Interrupted

    private suspend fun StateFlow<NetworkKind>.leaves(before: NetworkKind) = withTimeoutOrNull(settleMs) { first { it != before } } != null

    private fun reason(failure: LoadFailure) = if (failure == LoadFailure.ServerSilent && !network.online()) LoadFailure.NoInternet else failure

    private fun QueueState.mayLoad(part: LoadPart, kind: NetworkKind) =
        kind == NetworkKind.UNMETERED || (kind == NetworkKind.METERED && part in anyNetwork)

    /** Worauf die Schlange wartet, wenn gerade kein offenes Teil laden darf. */
    private fun QueueState.waiting() = if (open.any { it in anyNetwork }) QueuePhase.WAITS_FOR_INTERNET else QueuePhase.WAITS_FOR_WIFI

    private fun isHere(part: LoadPart) = loaders.getValue(part.kind).isHere(part.name)

    /** Reicht der Platz für alles Offene? Was von laufenden Teilen schon da ist, zählt nicht noch einmal. */
    private fun noSpaceFor(open: List<LoadPart>): StartResult.NoSpace? {
        val free = freeBytes()
        fun needed(parts: List<LoadPart>) = parts.spaceBytes() - parts.sumOf { loaders.getValue(it.kind).receivedBytes(it.name) }
        val withoutMap = open.filter { it.kind != PartKind.MAP }
        return if (needed(open) <= free) null
        else StartResult.NoSpace(needed(open), free, fitsWithoutMap = withoutMap.size in 1..<open.size && needed(withoutMap) <= free)
    }

    private fun show(next: QueueState) {
        val last = current.value
        if (next.open != last.open || next.anyNetwork != last.anyNetwork) planFile.write(next.open.associateWith { it in next.anyNetwork })
        loaders.values.forEach { it.reserve(next.phase == QueuePhase.LOADING) } // zuerst: Wer „lädt“ sieht, findet die anderen schon gesperrt
        current.value = next
    }

    private fun savedPlan(): QueueState {
        val saved = planFile.read().filterKeys { it.kind in loaders && !isHere(it) }
        return if (saved.isEmpty()) QueueState() else QueueState(QueuePhase.STOPPED, saved.keys.sortedBy { it.kind }, saved.filterValues { it }.keys)
    }

    private companion object {
        /** Ab dieser Menge fragt die App mobil erst nach. */
        const val ASK_FROM_BYTES = 50_000_000L

        /** So oft darf dasselbe Teil im mobilen Netz verloren gehen, dann hält die Schlange an: Jeder neue Anfang kostet Datenvolumen. */
        const val MAX_LOSSES_MOBILE = 2

        /** Dasselbe im WLAN. */
        const val MAX_LOSSES_WIFI = 5
    }
}

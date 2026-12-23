package de.ctreitges.locuscraft.ui.area

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.area.AreaDownloads
import de.ctreitges.locuscraft.area.LoadPart
import de.ctreitges.locuscraft.area.LoadPlan
import de.ctreitges.locuscraft.area.MapPart
import de.ctreitges.locuscraft.area.PartKind
import de.ctreitges.locuscraft.area.StartResult
import de.ctreitges.locuscraft.area.parts
import de.ctreitges.locuscraft.ui.EndDialog
import de.ctreitges.locuscraft.ui.components.TsConfirmDialog

/** Was die Schlange auf einen Tipp antwortet, wenn sie nicht lädt. */
internal sealed interface LoadAnswer {
    /** Rückfrage im mobilen Netz. [plan] = was der Tipp laden sollte, null bei „Noch einmal“. */
    data class AskMobile(val plan: LoadPlan?) : LoadAnswer
    data class NoSpace(val neededBytes: Long, val freeBytes: Long) : LoadAnswer
    data object NoInternet : LoadAnswer
}

/** Bringt jeden Tipp, der etwas lädt, zur Schlange [queue] und merkt sich ihre [answer]. [queue] fehlt, solange sie gelesen wird. */
internal class AreaLoading(private val queue: AreaDownloads?, answer: MutableState<LoadAnswer?>) {
    private var waiting by answer

    /** Erst mit der Schlange: Vorher könnte „Trotzdem laden“ nichts bewirken. */
    val answer get() = waiting.takeIf { queue != null }
    val actions = AreaLoadActions(onLoad = ::load, onLoadAll = ::start, onCancel = { queue?.cancel() })

    private fun load(row: AreaRow) {
        when (row.button) {
            RowButton.AGAIN -> start(null)
            RowButton.ANYWAY -> queue?.loadAnyway()
            else -> start(row.parts.toPlan())
        }
    }

    /** [plan] = null: „Noch einmal“, also alles, was die Schlange noch offen hat. [anyway] = auch, wenn es Geld kosten kann. */
    fun start(plan: LoadPlan?, anyway: Boolean = false) {
        val queue = queue ?: return
        waiting = when (val result = if (plan == null) queue.again(anyway) else queue.start(plan, anyway)) {
            StartResult.Started, StartResult.NothingToDo -> null
            StartResult.NoInternet -> LoadAnswer.NoInternet
            is StartResult.NoSpace -> LoadAnswer.NoSpace(result.neededBytes, result.freeBytes)
            is StartResult.AskMobile -> LoadAnswer.AskMobile(plan)
        }
    }

    fun dismiss() {
        waiting = null
    }
}

@Composable
internal fun rememberAreaLoading(queue: AreaDownloads?): AreaLoading {
    val answer = rememberSaveable(stateSaver = AnswerSaver) { mutableStateOf<LoadAnswer?>(null) }
    return remember(queue) { AreaLoading(queue, answer) }
}

/** Die offene Rückfrage. „Jetzt nicht“ ist vorgewählt; Zurück und Tippen daneben laden nichts. */
@Composable
internal fun LoadQuestion(loading: AreaLoading, onShowMaps: () -> Unit) {
    when (val answer = loading.answer) {
        is LoadAnswer.AskMobile -> EndDialog(
            stringResource(R.string.areasheet_mobile_title), stringResource(R.string.areasheet_mobile_text),
            keepLabel = stringResource(R.string.areasheet_not_now), endLabel = stringResource(R.string.areasheet_anyway),
            onKeep = loading::dismiss, onEnd = { loading.start(answer.plan, anyway = true) },
        )
        is LoadAnswer.NoSpace -> TsConfirmDialog(
            stringResource(R.string.areasheet_space_title),
            stringResource(R.string.areasheet_space_text, AreaFormat.needed(answer.neededBytes), AreaFormat.free(answer.freeBytes)),
            confirmLabel = stringResource(R.string.areasheet_see_maps), dismissLabel = stringResource(R.string.base_message_close),
            onConfirm = {
                loading.dismiss()
                onShowMaps()
            },
            onDismiss = loading::dismiss,
        )
        LoadAnswer.NoInternet, null -> Unit
    }
}

private fun List<LoadPart>.toPlan(): LoadPlan {
    fun names(kind: PartKind) = filter { it.kind == kind }.map { it.name }
    return LoadPlan(names(PartKind.ELEVATION), names(PartKind.ROUTING), names(PartKind.MAP).firstOrNull()?.let(MapPart::valueOf))
}

/** Übersteht das Drehen: vorn die Art, dahinter Teile oder Zahlen. „Kein Internet“ wird nicht gemerkt, der nächste Tipp sagt es wieder. */
private val AnswerSaver = Saver<LoadAnswer?, ArrayList<String>>(
    save = { answer ->
        when (answer) {
            is LoadAnswer.AskMobile -> answer.plan?.parts()?.mapTo(arrayListOf(SAVED_PLAN)) { "${it.kind} ${it.name}" } ?: arrayListOf(SAVED_AGAIN)
            is LoadAnswer.NoSpace -> arrayListOf(SAVED_SPACE, "${answer.neededBytes}", "${answer.freeBytes}")
            LoadAnswer.NoInternet, null -> null
        }
    },
    restore = { saved ->
        when (saved.first()) {
            SAVED_PLAN -> LoadAnswer.AskMobile(saved.drop(1).map { LoadPart(PartKind.valueOf(it.substringBefore(' ')), it.substringAfter(' ')) }.toPlan())
            SAVED_AGAIN -> LoadAnswer.AskMobile(null)
            else -> LoadAnswer.NoSpace(saved[1].toLong(), saved[2].toLong())
        }
    },
)
private const val SAVED_PLAN = "plan"
private const val SAVED_AGAIN = "again"
private const val SAVED_SPACE = "space"

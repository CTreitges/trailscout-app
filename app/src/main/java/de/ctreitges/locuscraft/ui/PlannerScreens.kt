package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.planner.PlanFormat
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.Planner
import de.ctreitges.locuscraft.planner.RouteSaving

/**
 * „Route speichern“: dasselbe Formular wie „Track bearbeiten“ (Name, Beschreibung, Aktivität, Ordner), vorbelegt
 * mit „Route <Datum>“, der Aktivität aus dem Profil und dem Ordner „Routen“ (leer, wenn es ihn ausgeblendet gibt —
 * sonst läge die Route unsichtbar darin). „Abbrechen“ führt zurück in den Planer, die Route bleibt dort.
 */
@Composable
fun PlannerSaveScreen(planner: PlannerController, folders: List<FolderEntity>, modifier: Modifier = Modifier) {
    val ready = planner.state as? PlanState.Ready ?: return
    val route = ready.route
    val folder = Planner.saveFolder(stringResource(R.string.planner_folder_default), folders)
    SaveTrackScreen(
        title = stringResource(R.string.planner_save_title),
        initial = RouteSaving.form(ready, planner.defaultName(), folder),
        summary = stringResource(
            R.string.planner_summary,
            PlanFormat.distance(ready.totalM),
            PlanFormat.duration(route.durationS),
            route.ascentM,
        ),
        folders = folders.map { it.name },
        onSave = planner::save,
        onCancel = { planner.saving = false },
        modifier = modifier,
        discardText = stringResource(R.string.form_unsaved_route),
        help = HelpPlace.PLANNER,
    )
}

/** Dialoge des Planers: Beenden mit Rückfrage und Format zum Teilen. */
@Composable
fun PlannerDialogs(planner: PlannerController) {
    if (planner.confirmClose) {
        PlannerCloseDialog(
            canSave = planner.state is PlanState.Ready,
            onSave = planner::saveInsteadOfClosing,
            onDiscard = planner::close,
            onKeep = planner::keepPlan,
        )
    }
    if (planner.sharing) {
        ShareFormatDialog(onPick = planner::share, onDismiss = { planner.sharing = false })
    }
}

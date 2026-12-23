package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.diagnostics.CrashNoticeDialog
import de.ctreitges.locuscraft.diagnostics.CrashReportDialog
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.ui.components.TsConfirmDialog
import de.ctreitges.locuscraft.ui.library.LibraryDialogs
import de.ctreitges.locuscraft.ui.library.UndoDelete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Wie [DialogButtonsTest], für die Rückfragen und Meldungen der App mit ihren längsten Texten. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MoreDialogButtonsTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)

    /** Rückfrage aus `EndDialog`. */
    private fun end(title: Int, body: String, keep: Int, end: Int) = DialogCase(text(title), listOf(text(keep), text(end))) { done ->
        EndDialog(text(title), body, text(keep), text(end), onKeep = { done(text(keep)) }, onEnd = { done(text(end)) })
    }

    /** Rückfrage aus `TsConfirmDialog`. */
    private fun confirm(title: Int, body: String, yes: Int, no: Int, help: HelpPlace? = null) =
        DialogCase(text(title), listOfNotNull(text(yes), text(no), help?.let { text(R.string.view_help) })) { done ->
            TsConfirmDialog(text(title), body, text(yes), { done(text(yes)) }, { done(text(no)) }, dismissLabel = text(no), help = help)
        }

    internal val cases = listOf(
        end(R.string.panel_nav_replace_title, text(R.string.panel_nav_replace_text), R.string.panel_nav_keep, R.string.panel_nav_replace),
        end(R.string.panel_stop_title, text(R.string.panel_stop_text, "3:12:45", "14,2 km"), R.string.save_continue, R.string.panel_stop_confirm),
        end(R.string.areasheet_mobile_title, text(R.string.areasheet_mobile_text), R.string.areasheet_not_now, R.string.areasheet_anyway),
        confirm(R.string.areasheet_space_title, text(R.string.areasheet_space_text, "1,4 GB", "999 MB"), R.string.areasheet_see_maps, R.string.base_message_close),
        confirm(R.string.first_power_title, text(R.string.first_power_text), R.string.first_power_open, R.string.first_power_ignore, HelpPlace.FIRST_RUN),
        confirm(R.string.first_notify_title, text(R.string.first_notify_text), R.string.location_continue, R.string.first_not_now, HelpPlace.FIRST_RUN),
        confirm(R.string.parking_replace_title, text(R.string.parking_replace_text), R.string.parking_replace, R.string.parking_replace_keep),
        confirm(
            R.string.lib_delete_folder_title, text(R.string.library_delete_folder_question, "Wanderungen in der Südeifel 2026", 214, 1893),
            R.string.library_delete, R.string.base_cancel,
        ),
        DialogCase("Absturz-Hinweis", listOf(text(R.string.first_crash_open), text(R.string.first_not_now))) { done ->
            CrashNoticeDialog({ done(text(R.string.first_crash_open)) }, { done(text(R.string.first_not_now)) })
        },
        DialogCase("Absturzbericht", listOf(text(R.string.first_crash_share), text(R.string.location_close))) { done ->
            CrashReportDialog(List(40) { "at de.ctreitges.locuscraft.Zeile$it" }.joinToString("\n"), { done(text(R.string.first_crash_share)) }, { done(text(R.string.location_close)) })
        },
        DialogCase("Löschfrage der Einstellungen", listOf(text(R.string.library_delete), text(R.string.point_cancel))) { done ->
            ConfirmDeleteDialog(
                text(R.string.set_map_delete_question, "Wanderkarte Eifel, Hunsrück und Westerwald mit Luxemburg 2026", "412 MB"),
                { done(text(R.string.library_delete)) }, { done(text(R.string.point_cancel)) },
            )
        },
        DialogCase(
            "Formular verlassen", listOf(text(R.string.base_save), text(R.string.form_discard)), closing = listOf(text(R.string.form_keep_editing)), open = "zurück",
        ) { done ->
            val close = rememberFormClose(changed = true, onSave = { done(text(R.string.base_save)) }, onDiscard = { done(text(R.string.form_discard)) })
            TextButton(close) { Text("zurück") }
        },
        DialogCase("Quellen der Karte", emptyList(), closing = listOf(text(R.string.base_message_close)), open = "Quellen") {
            MapSources("Quellen", fromFile = "OpenAndroMaps, OpenStreetMap-Mitwirkende, Höhen aus SRTM und amtlichen Laserdaten der Länder")
        },
        DialogCase(
            "Punkt nicht gespeichert", listOf(text(R.string.rec_action_storage)),
            closing = listOf(text(R.string.form_discard), text(R.string.form_recording_retry)),
        ) { done ->
            // Zustand wie nach dem Drehen: Der Schnellpunkt wartet noch auf eine Entscheidung.
            val library = remember {
                LibraryController(context, CoroutineScope(Dispatchers.Unconfined), MemoryLibraryDao(), undoDelete = UndoDelete()) {}.apply {
                    restoreState(Bundle().apply { putDoubleArray("quickPoint.spot", doubleArrayOf(50.0, 6.0)) })
                }
            }
            LibraryDialogs(library, onStorage = { done(text(R.string.rec_action_storage)) })
        },
    )

    @Test
    @Config(qualifiers = "w640dp-h360dp-land", fontScale = 1.3f)
    fun landscapeAt130Percent() = rule.assertEveryButtonWorks(cases)

    @Test
    @Config(qualifiers = "w640dp-h360dp-land", fontScale = 2f)
    fun landscapeAt200Percent() = rule.assertEveryButtonWorks(cases)

    @Test
    @Config(qualifiers = "w320dp-h645dp", fontScale = 2f)
    fun smallUprightAt200Percent() = rule.assertEveryButtonWorks(cases)
}

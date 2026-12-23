package de.ctreitges.locuscraft.help

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import de.ctreitges.locuscraft.R

/**
 * Ein Satz der Hilfe: [text] mit den Namen der echten Knöpfe ([labels]) und, wo es einen gibt, dem Zeichen des Knopfs. [tinted]: einfarbiges
 * Material-Symbol, das seine Farbe vom Bildschirm bekommt; eigene Zeichen (`ic_ts_…`) sind schon farbig.
 */
class HelpLine(@param:DrawableRes val icon: Int?, @param:StringRes val text: Int, val labels: List<Int>, val tinted: Boolean = false) {
    fun resolve(resources: Resources): String =
        resources.getString(text, *labels.map { resources.getString(it) }.toTypedArray())
}

/**
 * Eine Hilfeseite: höchstens sechs [steps], dazu „Klappt nicht?“ ([trouble]). [numbered] = false: Erklärungen ohne
 * Reihenfolge. [notes] ist ein eigener Absatz mit der Überschrift [notesTitle].
 */
class HelpPage(
    @param:StringRes val title: Int,
    val steps: List<HelpLine>,
    val trouble: List<HelpLine>,
    val numbered: Boolean = true,
    @param:StringRes val notesTitle: Int? = null,
    val notes: List<HelpLine> = emptyList(),
) {
    /** Die ganze Seite als ein Text zum Vorlesen. Ein Stück, weil vor dem Start der Stimme nur wenige Ansagen warten dürfen. */
    fun spoken(resources: Resources): String = buildList {
        add(resources.getString(title) + ".")
        steps.forEachIndexed { i, line ->
            val text = line.resolve(resources)
            add(if (numbered) resources.getString(R.string.help_step_spoken, i + 1, text) else text)
        }
        notesTitle?.let { add(resources.getString(it) + ".") }
        notes.forEach { add(it.resolve(resources)) }
        add(resources.getString(R.string.help_trouble))
        trouble.forEach { add(it.resolve(resources)) }
    }.joinToString("\n")
}

private fun step(@DrawableRes icon: Int, @StringRes text: Int, vararg labels: Int) = HelpLine(icon, text, labels.toList())

private fun material(@DrawableRes icon: Int, @StringRes text: Int, vararg labels: Int) = HelpLine(icon, text, labels.toList(), tinted = true)

private fun plain(@StringRes text: Int, vararg labels: Int) = HelpLine(null, text, labels.toList())

/** Texte einer Seite. Knopfnamen kommen aus den Texten der Knöpfe selbst, damit die Hilfe nicht veraltet. HelpTopicTest liest diese Datei. */
fun HelpTopic.page(): HelpPage = when (this) {
    HelpTopic.FIRST_STEPS -> HelpPage(
        title = R.string.help_start_title,
        steps = listOf(
            plain(R.string.help_start_1),
            step(R.drawable.ic_ts_maps, R.string.help_start_2, R.string.help_maps_title),
            step(R.drawable.ic_ts_follow_off, R.string.help_start_3),
            step(R.drawable.ic_ts_menu, R.string.help_start_4, R.string.shell_menu),
            step(R.drawable.ic_ts_record, R.string.help_start_5, R.string.recording_start),
            step(R.drawable.ic_ts_help, R.string.help_start_6, R.string.shell_menu, R.string.shell_group_help, R.string.help_open),
        ),
        trouble = listOf(plain(R.string.help_start_t1), plain(R.string.help_start_t2)),
    )
    HelpTopic.MAP -> HelpPage(
        title = R.string.help_map_title,
        steps = listOf(
            plain(R.string.help_map_1),
            material(R.drawable.ic_add, R.string.help_map_2),
            step(R.drawable.ic_ts_follow_off, R.string.help_map_3),
            plain(R.string.help_map_4),
            step(
                R.drawable.ic_ts_rotate, R.string.help_map_5,
                R.string.shell_menu, R.string.shell_group_map, R.string.shell_rotation, R.string.shell_rotation_course,
            ),
            plain(R.string.help_map_6),
        ),
        numbered = false,
        notesTitle = R.string.help_map_signs,
        notes = listOf(
            plain(R.string.help_map_needle1, R.string.shell_rotation_north),
            plain(R.string.help_map_needle2, R.string.shell_rotation_course),
            plain(R.string.help_map_needle3, R.string.shell_rotation_view, R.string.shell_rotation_course),
            plain(R.string.help_map_needle4),
            plain(R.string.help_map_needle5),
            step(R.drawable.ic_ts_follow_off, R.string.help_map_n1),
            step(R.drawable.ic_ts_follow, R.string.help_map_n2),
            step(R.drawable.ic_ts_follow_wait, R.string.help_map_n3),
        ),
        trouble = listOf(plain(R.string.help_map_t1, R.string.shell_rotation, R.string.shell_rotation_north), plain(R.string.help_map_t2)),
    )
    HelpTopic.LEGEND -> HelpPage(
        title = R.string.help_legend_title,
        steps = listOf(
            plain(R.string.help_legend_1),
            plain(R.string.help_legend_2),
            step(R.drawable.ic_ts_shade, R.string.help_legend_3, R.string.shell_menu, R.string.shell_group_map, R.string.view_shade),
            plain(R.string.help_legend_4),
            plain(R.string.help_legend_5),
            step(R.drawable.ic_ts_mode, R.string.help_legend_6, R.string.shell_menu, R.string.shell_group_map, R.string.view_mode),
        ),
        numbered = false,
        trouble = listOf(
            plain(R.string.help_legend_t1, R.string.help_maps_title),
            plain(R.string.help_legend_t2, R.string.shell_menu, R.string.shell_group_map, R.string.areasheet_title),
            plain(R.string.help_legend_t3),
        ),
    )
    HelpTopic.MAPS -> HelpPage(
        title = R.string.help_maps_title,
        steps = listOf(
            step(
                R.drawable.ic_ts_settings, R.string.help_maps_1,
                R.string.shell_menu, R.string.shell_group_help, R.string.settings_open, R.string.set_page_maps,
            ),
            plain(R.string.help_maps_2, R.string.maps_get),
            plain(R.string.help_maps_3, R.string.map_add),
            plain(R.string.help_maps_4),
            step(R.drawable.ic_ts_maps, R.string.help_maps_5, R.string.shell_menu, R.string.shell_group_map, R.string.shell_choose_map),
            plain(R.string.help_maps_6, R.string.set_page_maps, R.string.maps_part_delete),
        ),
        trouble = listOf(
            plain(R.string.help_maps_t1), plain(R.string.help_maps_t2),
            plain(R.string.help_maps_t3, R.string.routing_data, R.string.shell_menu, R.string.shell_group_map, R.string.areasheet_title),
        ),
    )
    HelpTopic.RECORDING -> HelpPage(
        title = R.string.help_rec_title,
        steps = listOf(
            step(R.drawable.ic_ts_record, R.string.help_rec_1, R.string.recording_start, R.string.activity_walk, R.string.activity_bike),
            plain(R.string.help_rec_2),
            material(R.drawable.ic_pause, R.string.help_rec_3, R.string.recording_pause, R.string.recording_resume),
            material(R.drawable.ic_stop, R.string.help_rec_4, R.string.recording_stop),
            plain(R.string.help_rec_5, R.string.form_recording_rename, R.string.save_continue, R.string.save_discard),
            step(R.drawable.ic_ts_library, R.string.help_rec_6, R.string.shell_menu, R.string.shell_group_tours, R.string.library_open),
        ),
        notesTitle = R.string.ride_title,
        notes = listOf(step(R.drawable.ic_ts_bigview, R.string.wire2_rec_ride, R.string.shell_menu, R.string.shell_group_go, R.string.ride_title)),
        trouble = listOf(plain(R.string.help_rec_t1), plain(R.string.help_rec_t2, R.string.rec_action_resume), plain(R.string.help_rec_t3)),
    )
    HelpTopic.PLANNING -> HelpPage(
        title = R.string.help_plan_title,
        steps = listOf(
            step(
                R.drawable.ic_ts_route, R.string.help_plan_1,
                R.string.shell_menu, R.string.shell_group_plan, R.string.planner_open, R.string.planner_hiking, R.string.planner_bike,
            ),
            material(R.drawable.ic_my_location, R.string.help_plan_2, R.string.panel_from_here),
            plain(R.string.help_plan_3),
            material(R.drawable.ic_undo, R.string.help_plan_4, R.string.panel_undo),
            material(R.drawable.ic_save, R.string.help_plan_5, R.string.panel_profile, R.string.planner_save),
            step(
                R.drawable.ic_ts_round, R.string.help_plan_6,
                R.string.shell_menu, R.string.shell_group_plan, R.string.rtui_round, R.string.rtui_other_round,
            ),
        ),
        trouble = listOf(plain(R.string.help_plan_t1, R.string.panel_load), plain(R.string.help_plan_t2), plain(R.string.help_plan_t3)),
    )
    HelpTopic.GUIDANCE -> HelpPage(
        title = R.string.help_guide_title,
        steps = listOf(
            material(R.drawable.ic_navigation, R.string.help_guide_1, R.string.panel_start),
            step(
                R.drawable.ic_ts_library, R.string.help_guide_2,
                R.string.shell_menu, R.string.shell_group_tours, R.string.library_open, R.string.nav_follow_track,
                R.string.lib_follow_start, R.string.lib_follow_end,
            ),
            plain(R.string.help_guide_3),
            material(R.drawable.ic_warning, R.string.help_guide_4),
            plain(R.string.help_guide_5, R.string.import_button, R.string.library_open),
            step(
                R.drawable.ic_ts_backstart, R.string.help_guide_6,
                R.string.shell_menu, R.string.shell_group_go, R.string.help_name_back_start, R.string.panel_nav_stop,
            ),
        ),
        numbered = false,
        trouble = listOf(
            plain(R.string.help_guide_t1, R.string.settings_open, R.string.set_page_navigation, R.string.settings_voice_switch),
            plain(R.string.help_guide_t2, R.string.help_name_no_turns),
            plain(R.string.help_guide_t3),
        ),
    )
    HelpTopic.FIND -> HelpPage(
        title = R.string.help_find_title,
        steps = listOf(
            step(
                R.drawable.ic_ts_search, R.string.help_find_1,
                R.string.shell_menu, R.string.shell_group_find, R.string.search_open, R.string.search_go,
            ),
            plain(R.string.help_find_2, R.string.find_online),
            plain(R.string.help_find_3, R.string.find_show, R.string.find_route),
            step(R.drawable.ic_ts_nearby, R.string.help_find_4, R.string.shell_menu, R.string.shell_group_find, R.string.find_nearby),
            step(R.drawable.ic_ts_coords, R.string.help_find_5, R.string.shell_menu, R.string.shell_group_find, R.string.coordinates_open),
        ),
        trouble = listOf(plain(R.string.help_find_t1), plain(R.string.help_find_t2), plain(R.string.help_find_t3, R.string.find_nearby)),
    )
    HelpTopic.POINTS -> HelpPage(
        title = R.string.help_point_title,
        steps = listOf(
            step(R.drawable.ic_ts_point, R.string.help_point_1, R.string.quick_point),
            step(
                R.drawable.ic_ts_point, R.string.help_point_2,
                R.string.shell_menu, R.string.shell_group_go, R.string.mappoint_open, R.string.mappoint_place,
            ),
            plain(R.string.help_point_3, R.string.point_photo_take, R.string.pointplace_move),
            step(
                R.drawable.ic_ts_parking, R.string.help_point_4,
                R.string.shell_menu, R.string.shell_group_go, R.string.parking_title, R.string.parking_set,
            ),
            step(R.drawable.ic_ts_parking, R.string.help_point_5, R.string.parking_title, R.string.parking_go),
            material(R.drawable.ic_delete, R.string.help_point_6, R.string.point_delete),
        ),
        numbered = false,
        trouble = listOf(plain(R.string.help_point_t1, R.string.quick_point), plain(R.string.help_point_t2, R.string.library_open), plain(R.string.help_point_t3)),
    )
    HelpTopic.TOURS -> HelpPage(
        title = R.string.help_tours_title,
        steps = listOf(
            step(R.drawable.ic_ts_library, R.string.help_tours_1, R.string.shell_menu, R.string.shell_group_tours, R.string.library_open),
            plain(R.string.help_tours_2, R.string.library_on_map),
            plain(R.string.help_tours_3, R.string.library_show_on_map),
            material(R.drawable.ic_share, R.string.help_tours_4, R.string.share),
            step(R.drawable.ic_ts_import, R.string.help_tours_5, R.string.shell_menu, R.string.shell_group_tours, R.string.shell_import_file),
            material(R.drawable.ic_delete, R.string.help_tours_6, R.string.library_delete, R.string.quick_point_undo),
        ),
        numbered = false,
        trouble = listOf(
            plain(R.string.help_tours_t1, R.string.library_show_all),
            plain(R.string.help_tours_t2, R.string.library_on_map),
            plain(R.string.help_tours_t3),
        ),
    )
    HelpTopic.BACKUP -> HelpPage(
        title = R.string.help_backup_title,
        steps = listOf(
            step(
                R.drawable.ic_ts_settings, R.string.help_backup_1,
                R.string.shell_menu, R.string.shell_group_help, R.string.settings_open, R.string.backup_title,
            ),
            plain(R.string.help_backup_2, R.string.backup_start, R.string.backupsend_send),
            plain(R.string.help_backup_3),
            plain(R.string.help_backup_4, R.string.backup_title),
            plain(R.string.help_backup_5, R.string.set_restore_pick),
            plain(R.string.help_backup_6, R.string.set_restore_confirm),
        ),
        trouble = listOf(plain(R.string.help_backup_t1), plain(R.string.help_backup_t2, R.string.help_maps_title), plain(R.string.help_backup_t3)),
    )
    HelpTopic.INTERNET -> HelpPage(
        title = R.string.help_net_title,
        steps = listOf(
            plain(R.string.help_net_1),
            step(
                R.drawable.ic_ts_weather, R.string.help_net_2,
                R.string.shell_menu, R.string.shell_group_plan, R.string.help_name_weather, R.string.help_name_weather_get,
            ),
            plain(R.string.help_net_3),
            step(R.drawable.ic_ts_search, R.string.help_net_4),
            step(R.drawable.ic_ts_sharepos, R.string.help_net_5, R.string.shell_menu, R.string.shell_group_help, R.string.share_location_open),
            plain(R.string.help_net_6),
        ),
        numbered = false,
        notesTitle = R.string.wire2_net_title,
        notes = listOf(
            plain(R.string.wire2_net_maps),
            plain(R.string.wire2_net_routes),
            plain(R.string.wire2_net_heights),
            plain(R.string.wire2_net_ip),
        ),
        trouble = listOf(plain(R.string.help_net_t1), plain(R.string.help_net_t2), plain(R.string.help_net_t3)),
    )
    HelpTopic.TROUBLE -> HelpPage(
        title = R.string.help_fix_title,
        steps = listOf(
            step(R.drawable.ic_ts_follow_wait, R.string.help_fix_1),
            material(R.drawable.ic_volume_up, R.string.help_fix_2, R.string.settings_open, R.string.set_page_navigation, R.string.settings_voice_test),
            step(R.drawable.ic_ts_gps, R.string.help_fix_3),
            plain(R.string.help_fix_4, R.string.settings_open, R.string.set_page_navigation, R.string.settings_keep_screen_on),
            step(R.drawable.ic_ts_maps, R.string.help_fix_5, R.string.shell_menu, R.string.shell_group_map, R.string.shell_choose_map),
            plain(R.string.help_fix_6),
        ),
        numbered = false,
        trouble = listOf(
            plain(R.string.help_fix_t1),
            plain(R.string.help_fix_t2),
            plain(R.string.wire2_fix_t3, R.string.quick_point_undo, R.string.base_message_close),
        ),
    )
}

/** Zeichen des Themas in der Übersicht: das der Gruppe oder Funktion, um die es geht. */
@DrawableRes
fun HelpTopic.icon(): Int = when (this) {
    HelpTopic.FIRST_STEPS -> R.drawable.ic_ts_group_go
    HelpTopic.MAP -> R.drawable.ic_ts_group_map
    HelpTopic.LEGEND -> R.drawable.ic_ts_mode
    HelpTopic.MAPS -> R.drawable.ic_ts_maps
    HelpTopic.RECORDING -> R.drawable.ic_ts_record
    HelpTopic.PLANNING -> R.drawable.ic_ts_route
    HelpTopic.GUIDANCE -> R.drawable.ic_ts_follow
    HelpTopic.FIND -> R.drawable.ic_ts_search
    HelpTopic.POINTS -> R.drawable.ic_ts_point
    HelpTopic.TOURS -> R.drawable.ic_ts_library
    HelpTopic.BACKUP -> R.drawable.ic_ts_import
    HelpTopic.INTERNET -> R.drawable.ic_ts_weather
    HelpTopic.TROUBLE -> R.drawable.ic_ts_help
}

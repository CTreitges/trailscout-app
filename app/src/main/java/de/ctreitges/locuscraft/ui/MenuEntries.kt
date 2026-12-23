package de.ctreitges.locuscraft.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import de.ctreitges.locuscraft.R

/** Gruppen des Menüs, in der Reihenfolge der linken Spalte (docs/design/map-screen.md §4). */
enum class MenuGroup(@param:DrawableRes val icon: Int, @param:StringRes val label: Int) {
    FIND(R.drawable.ic_ts_group_find, R.string.shell_group_find),
    PLAN(R.drawable.ic_ts_group_plan, R.string.shell_group_plan),
    GO(R.drawable.ic_ts_group_go, R.string.shell_group_go),
    MAP(R.drawable.ic_ts_group_map, R.string.shell_group_map),
    TOURS(R.drawable.ic_ts_group_tours, R.string.shell_group_tours),
    HELP(R.drawable.ic_ts_group_help, R.string.shell_group_help),
}

/**
 * Alle Funktionen des Menüs; je Gruppe gilt die Reihenfolge hier. Eine neue Funktion braucht hier eine Zeile, in
 * [MenuActions] ihren Handler und in [run] die Zuordnung (fehlt sie, übersetzt die App nicht).
 */
enum class MenuEntry(val group: MenuGroup, @param:DrawableRes val icon: Int, @param:StringRes val label: Int) {
    SEARCH(MenuGroup.FIND, R.drawable.ic_ts_search, R.string.search_open),
    NEARBY(MenuGroup.FIND, R.drawable.ic_ts_nearby, R.string.find_nearby),
    COORDINATES(MenuGroup.FIND, R.drawable.ic_ts_coords, R.string.coordinates_open),
    PLAN_ROUTE(MenuGroup.PLAN, R.drawable.ic_ts_route, R.string.planner_open),
    ROUND_TRIP(MenuGroup.PLAN, R.drawable.ic_ts_round, R.string.rtui_round),
    MEASURE(MenuGroup.PLAN, R.drawable.ic_ts_measure, R.string.rtui_measure),
    WEATHER(MenuGroup.PLAN, R.drawable.ic_ts_weather, R.string.help_name_weather),
    PARKING(MenuGroup.GO, R.drawable.ic_ts_parking, R.string.parking_title),
    BACK_TO_START(MenuGroup.GO, R.drawable.ic_ts_backstart, R.string.help_name_back_start),
    MAP_POINT(MenuGroup.GO, R.drawable.ic_ts_point, R.string.mappoint_open),
    RIDE(MenuGroup.GO, R.drawable.ic_ts_bigview, R.string.ride_title),
    COMPASS(MenuGroup.GO, R.drawable.ic_ts_gps, R.string.compass_open),
    CHOOSE_MAP(MenuGroup.MAP, R.drawable.ic_ts_maps, R.string.shell_choose_map),
    AREA_DATA(MenuGroup.MAP, R.drawable.ic_ts_import, R.string.areasheet_title),
    MODE(MenuGroup.MAP, R.drawable.ic_ts_mode, R.string.view_mode),
    SHADE(MenuGroup.MAP, R.drawable.ic_ts_shade, R.string.view_shade),
    ROTATION(MenuGroup.MAP, R.drawable.ic_ts_rotate, R.string.shell_rotation),
    LIBRARY(MenuGroup.TOURS, R.drawable.ic_ts_library, R.string.library_open),
    IMPORT_FILE(MenuGroup.TOURS, R.drawable.ic_ts_import, R.string.shell_import_file),
    SHARE_LOCATION(MenuGroup.HELP, R.drawable.ic_ts_sharepos, R.string.share_location_open),
    HELP(MenuGroup.HELP, R.drawable.ic_ts_help, R.string.help_open),
    SETTINGS(MenuGroup.HELP, R.drawable.ic_ts_settings, R.string.settings_open),
}

/** Was die Einträge des Menüs auslösen. */
data class MenuActions(
    val onSearch: () -> Unit,
    val onNearby: () -> Unit,
    val onCoordinates: () -> Unit,
    val onPlanRoute: () -> Unit,
    val onRoundTrip: () -> Unit,
    val onMeasure: () -> Unit,
    val onWeather: () -> Unit,
    val onRide: () -> Unit,
    val onParking: () -> Unit,
    val onMapPoint: () -> Unit,
    val onCompass: () -> Unit,
    val onChooseMap: () -> Unit,
    val onAreaData: () -> Unit,
    val onMode: () -> Unit,
    val onShade: () -> Unit,
    val onRotation: () -> Unit,
    val onLibrary: () -> Unit,
    val onImportFile: () -> Unit,
    val onShareLocation: () -> Unit,
    val onHelp: () -> Unit,
    val onSettings: () -> Unit,
    /** Den bisher aufgezeichneten Weg zurück führen. */
    val onBackToStart: () -> Unit = {},
)

fun MenuEntry.run(actions: MenuActions) = when (this) {
    MenuEntry.SEARCH -> actions.onSearch()
    MenuEntry.NEARBY -> actions.onNearby()
    MenuEntry.COORDINATES -> actions.onCoordinates()
    MenuEntry.PLAN_ROUTE -> actions.onPlanRoute()
    MenuEntry.ROUND_TRIP -> actions.onRoundTrip()
    MenuEntry.MEASURE -> actions.onMeasure()
    MenuEntry.WEATHER -> actions.onWeather()
    MenuEntry.RIDE -> actions.onRide()
    MenuEntry.PARKING -> actions.onParking()
    MenuEntry.MAP_POINT -> actions.onMapPoint()
    MenuEntry.COMPASS -> actions.onCompass()
    MenuEntry.CHOOSE_MAP -> actions.onChooseMap()
    MenuEntry.AREA_DATA -> actions.onAreaData()
    MenuEntry.MODE -> actions.onMode()
    MenuEntry.SHADE -> actions.onShade()
    MenuEntry.ROTATION -> actions.onRotation()
    MenuEntry.LIBRARY -> actions.onLibrary()
    MenuEntry.IMPORT_FILE -> actions.onImportFile()
    MenuEntry.SHARE_LOCATION -> actions.onShareLocation()
    MenuEntry.HELP -> actions.onHelp()
    MenuEntry.SETTINGS -> actions.onSettings()
    MenuEntry.BACK_TO_START -> actions.onBackToStart()
}

/** Einträge, die gerade nicht gehen, mit dem Grund: Sie bleiben sichtbar. [recording] = es läuft eine Aufzeichnung. */
fun blockedEntries(planning: Boolean, navigating: Boolean, hasMap: Boolean = true, recording: Boolean = true): Map<MenuEntry, Int> = buildMap {
    when {
        planning -> put(MenuEntry.PLAN_ROUTE, R.string.shell_blocked_planning)
        navigating -> listOf(MenuEntry.PLAN_ROUTE, MenuEntry.ROUND_TRIP).forEach { put(it, R.string.shell_blocked_navigating) }
        !hasMap -> listOf(MenuEntry.PLAN_ROUTE, MenuEntry.ROUND_TRIP, MenuEntry.MEASURE).forEach { put(it, R.string.shell2_blocked_no_map) }
    }
    if (!hasMap) put(MenuEntry.MAP_POINT, R.string.mappoint_needs_map)
    if (!recording) put(MenuEntry.BACK_TO_START, R.string.lib_back_start_blocked)
}

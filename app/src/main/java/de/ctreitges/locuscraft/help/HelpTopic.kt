package de.ctreitges.locuscraft.help

/** Die Hilfeseiten in der Reihenfolge der Übersicht. Die Texte dazu stehen in [page] (HelpContent.kt). */
enum class HelpTopic {
    FIRST_STEPS,
    MAP,
    LEGEND,
    MAPS,
    RECORDING,
    PLANNING,
    GUIDANCE,
    FIND,
    POINTS,
    TOURS,
    BACKUP,
    EMERGENCY,
    INTERNET,
    TROUBLE,
}

/** Stelle in der App, an der ein „?“ steht, und die Seite, die es öffnet. Jede Seite ist von mindestens einer Stelle erreichbar. */
enum class HelpPlace(val topic: HelpTopic) {
    FIRST_RUN(HelpTopic.FIRST_STEPS),
    EMPTY_MAP(HelpTopic.FIRST_STEPS),
    MAP_ROTATION(HelpTopic.MAP),
    MAP_VIEW(HelpTopic.LEGEND),
    HILL_SHADING(HelpTopic.LEGEND),
    MAPS_AND_DATA(HelpTopic.MAPS),
    RECORDING_PROFILE(HelpTopic.RECORDING),
    RECORDING_PANEL(HelpTopic.RECORDING),
    PLANNER(HelpTopic.PLANNING),
    ROUND_TRIP(HelpTopic.PLANNING),
    NAVIGATION(HelpTopic.GUIDANCE),
    TRACK(HelpTopic.GUIDANCE),
    SEARCH(HelpTopic.FIND),
    NEARBY(HelpTopic.FIND),
    COORDINATES(HelpTopic.FIND),
    POINT(HelpTopic.POINTS),
    POINT_ON_MAP(HelpTopic.POINTS),
    PARKING(HelpTopic.POINTS),
    LIBRARY(HelpTopic.TOURS),
    IMPORT(HelpTopic.TOURS),
    BACKUP(HelpTopic.BACKUP),
    EMERGENCY(HelpTopic.EMERGENCY),
    WEATHER(HelpTopic.INTERNET),
    SEARCH_ONLINE(HelpTopic.INTERNET),
    COMPASS(HelpTopic.TROUBLE),
    PROBLEM(HelpTopic.TROUBLE),
}

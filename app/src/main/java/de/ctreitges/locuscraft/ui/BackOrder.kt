package de.ctreitges.locuscraft.ui

/** Was „Zurück“ auf dem Kartenbildschirm schließt, das Oberste zuerst. */
enum class BackTarget {
    COMPASS, PARKING, COORDINATE_ENTRY, SHARING, NEARBY, SEARCH, MAP_POINT, TARGET, TRACK_IMAGE, TRACK_FORM, SCREEN,
    OTHER_WORK, PLANNER_FORM, PLANNER_POINT, PLANNER,
}

/** Was gerade offen ist. Menü, Aufgeklapptes, Große Anzeige und Hilfe fehlen hier: Sie schließen sich selbst, vor allem anderen. */
data class BackState(
    val compass: Boolean = false,
    /** Parkplatz-Seite; „Richtung im Kompass“ legt den Kompass darüber. */
    val parking: Boolean = false,
    /** Eingabe und „Mein Standort“ liegen über der Suche: Die Eingabe geht auch von dort aus auf. */
    val coordinateEntry: Boolean = false,
    val sharing: Boolean = false,
    /** „In der Nähe“ über der Suche; schließt in Schritten (Liste, Kacheln bzw. Suche, Karte). */
    val nearby: Boolean = false,
    val search: Boolean = false,
    /** Fadenkreuz von „Punkt auf der Karte“; liegt vor Ziel und Planer. */
    val mapPoint: Boolean = false,
    /** Markiertes Ziel (Koordinaten, Suchtreffer). */
    val target: Boolean = false,
    val pointForm: Boolean = false,
    val trackForm: Boolean = false,
    val trackImage: Boolean = false,
    /** Bibliothek oder Einstellungen. */
    val screen: Boolean = false,
    /** Messen oder Rundtour in der Leiste, also ohne offenen Planer ([WorkSwitch.otherShown]). */
    val otherWork: Boolean = false,
    val planner: Boolean = false,
    /** „Speichern“ im Planer gewählt; zu sehen ist das Formular erst mit fertiger Route. */
    val plannerForm: Boolean = false,
    val plannerFormShown: Boolean = false,
    val plannerPoint: Boolean = false,
)

/**
 * Reihenfolge laut map-screen.md §2.2: Ein markiertes Ziel geht vor dem Planer, weil es über ihm liegt. null = Android
 * schließt die App. Punkt- und Track-Formular fragen bei Änderungen selbst nach (FormGuard); [BackTarget.TRACK_FORM]
 * gilt nur, solange das Formular noch lädt.
 */
fun backTarget(state: BackState): BackTarget? = with(state) {
    val onMap = !pointForm && !trackForm && !screen && !plannerFormShown
    when {
        compass -> BackTarget.COMPASS
        parking -> BackTarget.PARKING
        pointForm -> null
        onMap && coordinateEntry -> BackTarget.COORDINATE_ENTRY
        onMap && sharing -> BackTarget.SHARING
        onMap && nearby -> BackTarget.NEARBY
        onMap && search -> BackTarget.SEARCH
        onMap && mapPoint -> BackTarget.MAP_POINT
        onMap && target -> BackTarget.TARGET
        (screen || trackForm) && trackImage -> BackTarget.TRACK_IMAGE
        trackForm -> BackTarget.TRACK_FORM
        screen -> BackTarget.SCREEN
        otherWork -> BackTarget.OTHER_WORK
        !planner -> null
        plannerForm -> BackTarget.PLANNER_FORM
        plannerPoint -> BackTarget.PLANNER_POINT
        else -> BackTarget.PLANNER
    }
}

package de.ctreitges.locuscraft.navigation

/**
 * Abweichung von Route oder Track mit Hysterese: erst [GuidanceRules.fixesToLeave] Fixes in Folge über
 * [GuidanceRules.offRouteM] gelten als „verlassen“, erst [GuidanceRules.fixesToReturn] Fixes in Folge unter
 * [GuidanceRules.backOnRouteM] als „zurück“. Dazwischen bleibt der Zustand; ungenaue Fixes zählen nicht.
 */
class DeviationDetector(private val rules: GuidanceRules) {
    enum class Change { LEFT, RETURNED }

    var isOff = false
        private set

    private var farInRow = 0
    private var nearInRow = 0

    /** Neuer Abstand zur Linie; liefert den Wechsel, falls dieser Fix einen auslöst. */
    fun update(offsetM: Double, accuracyM: Double?): Change? {
        if (accuracyM != null && accuracyM > rules.maxAccuracyM) return null
        if (!isOff) {
            farInRow = if (offsetM > rules.offRouteM) farInRow + 1 else 0
            if (farInRow >= rules.fixesToLeave) {
                isOff = true
                nearInRow = 0
                return Change.LEFT
            }
        } else {
            nearInRow = if (offsetM <= rules.backOnRouteM) nearInRow + 1 else 0
            if (nearInRow >= rules.fixesToReturn) {
                isOff = false
                farInRow = 0
                return Change.RETURNED
            }
        }
        return null
    }
}

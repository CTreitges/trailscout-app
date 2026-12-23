package de.ctreitges.locuscraft.planner

/**
 * Plan mit seiner Vorgeschichte für „Rückgängig“ (Befund K13: ein Fehltipp ist sonst nicht zurückzunehmen). Jede
 * Änderung läuft über [change]; gemerkt werden höchstens [LIMIT] frühere Stände, der älteste fällt heraus.
 */
class PlanHistory private constructor(val plan: RoutePlan, private val past: List<RoutePlan>) {
    constructor(plan: RoutePlan = RoutePlan()) : this(plan, emptyList())

    /** „Rückgängig“ anbieten. */
    val canUndo: Boolean get() = past.isNotEmpty()

    /** So viele Schritte nimmt „Rückgängig“ noch zurück. */
    val steps: Int get() = past.size

    /** Neuer Stand. Andere Punkte, ein anderes Profil oder eine andere Strecke sind ein Schritt; einen Punkt zu wählen ist keiner. */
    fun change(next: RoutePlan): PlanHistory {
        val step = next.points != plan.points || next.profile != plan.profile || next.alternative != plan.alternative
        return PlanHistory(next, if (step) (past + plan).takeLast(LIMIT) else past)
    }

    /**
     * Letzten Schritt zurücknehmen; ohne Vorgeschichte unverändert. Danach ist kein Punkt gewählt, sonst würde der
     * nächste Tipp denselben Punkt gleich wieder verschieben.
     */
    fun undo(): PlanHistory =
        if (past.isEmpty()) this else PlanHistory(past.last().copy(selected = null), past.dropLast(1))

    companion object {
        const val LIMIT = 50
    }
}

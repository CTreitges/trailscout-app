package de.ctreitges.locuscraft.navigation

import kotlin.math.abs

/**
 * Verfolgt die Lage auf einer Linie über die Fixes hinweg. Ein Fix ist [Located.trusted], wenn er nah an der Linie
 * liegt (≤ [GuidanceRules.offRouteM]) und genau genug ist; nur solche Fixes verschieben die Lage, schalten Abbiegungen
 * weiter und lösen „Ziel erreicht“ aus. Ein Sprung außerhalb des Suchfensters gilt erst, wenn der nächste Fix ihn
 * bestätigt — ein einzelner Ausreißer überspringt so keine Abbiegungen (Review PR #22).
 */
internal class LineTracker(private val line: RouteLine, private val rules: GuidanceRules) {
    /** [projection] = Lage dieses Fixes (Abstand, Fußpunkt); [alongM] = Laufmeter der letzten verlässlichen Lage. */
    data class Located(val projection: Projection, val trusted: Boolean, val alongM: Double)

    private var last = line.start
    private var pendingJump: Projection? = null
    private var hasTrusted = false

    fun locate(fix: NavFix): Located {
        val projection = line.project(fix.point, last, rules.offRouteM)
        val accurate = fix.accuracyM == null || fix.accuracyM <= rules.maxAccuracyM
        var trusted = accurate && projection.offsetM <= rules.offRouteM
        // Vor dem ersten verlässlichen Fix gibt es nichts zu bestätigen (Einstieg mitten in einen Track).
        if (trusted && projection.jumped && hasTrusted) {
            val pending = pendingJump
            if (pending == null || abs(pending.alongM - projection.alongM) > JUMP_CONFIRM_M) {
                pendingJump = projection
                trusted = false
            }
        }
        if (trusted) {
            last = projection
            pendingJump = null
            hasTrusted = true
        }
        return Located(projection, trusted, last.alongM)
    }

    private companion object {
        /** Zwei Sprung-Fixes gelten als dieselbe Stelle, wenn sie höchstens so weit auseinander liegen. */
        const val JUMP_CONFIRM_M = 50.0
    }
}

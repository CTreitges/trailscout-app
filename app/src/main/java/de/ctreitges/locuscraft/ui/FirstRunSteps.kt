package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.location.LocationAccess

/** Wofür gerade gefragt wird; danach geht es genau dort weiter. */
enum class FirstRunPurpose { RECORD, GUIDE }

/** Ein Hinweis mit Grund, immer nur einer auf dem Bildschirm. */
enum class FirstRunStep { LOCATION, NOTIFICATIONS, POWER_SAVING }

/** Stand am Handy, bei jedem Schritt neu gelesen. */
data class FirstRunFacts(val access: LocationAccess, val notifications: Boolean, val powerSaving: Boolean)

/** Was die App sich über Neustarts hinweg merkt. */
interface FirstRunMemory {
    /** Nach der Benachrichtigung wird genau einmal gefragt; ohne sie läuft die Aufzeichnung trotzdem. */
    var notificationsAsked: Boolean

    /** Hinweis zum Energiesparen gezeigt; gilt, bis es zwischendurch einmal aus war. */
    var powerSavingShown: Boolean
}

/**
 * Vor Aufzeichnung und Navigation: Erlaubnisse einzeln und mit Grund (S23), dann der Hinweis zum Energiesparen (V19,
 * nur vor einer Aufzeichnung). Ist alles geklärt, folgt sofort [onReady] ohne Rückfrage. Ohne genauen Standort geht es
 * nicht weiter ([onRefused]).
 */
class FirstRunSteps(
    private val memory: FirstRunMemory,
    private val facts: () -> FirstRunFacts,
    /** Android fragen (Erlaubnis) bzw. die Einstellung öffnen (Energiesparen). */
    private val ask: (FirstRunStep) -> Unit,
    private val onReady: (FirstRunPurpose) -> Unit,
    private val onRefused: (FirstRunPurpose) -> Unit,
) {
    /** Offener Hinweis; null = keiner (auch während Android fragt). */
    var step by mutableStateOf<FirstRunStep?>(null)
        private set
    private var purpose: FirstRunPurpose? = null

    /** Benachrichtigung nicht erlaubt: einmal sagen, was damit fehlt und wo man sie einschaltet (V14). */
    private var hintDue = false

    fun start(purpose: FirstRunPurpose) {
        this.purpose = purpose
        if (!facts().powerSaving) memory.powerSavingShown = false
        advance()
    }

    /** „Weiter“ bzw. „Einstellung öffnen“. */
    fun confirm() {
        val confirmed = step ?: return
        step = null
        ask(confirmed)
        if (confirmed == FirstRunStep.POWER_SAVING) leavePowerSaving()
    }

    /** „Nicht jetzt“, Zurück oder daneben getippt. */
    fun skip() {
        val skipped = step ?: return
        step = null
        when (skipped) {
            FirstRunStep.LOCATION -> purpose = null
            FirstRunStep.NOTIFICATIONS -> {
                memory.notificationsAsked = true
                hintDue = true
                advance()
            }
            FirstRunStep.POWER_SAVING -> leavePowerSaving()
        }
    }

    fun onLocationAnswer() {
        val asked = purpose ?: return
        if (facts().access == LocationAccess.PRECISE) {
            advance()
        } else {
            purpose = null
            onRefused(asked)
        }
    }

    fun onNotificationsAnswer() {
        memory.notificationsAsked = true
        hintDue = true
        advance()
    }

    /** Liefert genau einmal true, wenn der Hinweis zur fehlenden Benachrichtigung aussteht. */
    fun takeHint(): Boolean = (hintDue && !facts().notifications).also { hintDue = false }

    fun restoreState(saved: Bundle?) {
        purpose = saved?.getString(KEY_PURPOSE)?.let(FirstRunPurpose::valueOf)
        step = saved?.getString(KEY_STEP)?.let(FirstRunStep::valueOf)
        hintDue = saved?.getBoolean(KEY_HINT) ?: false
    }

    fun saveState(outState: Bundle) {
        outState.putString(KEY_PURPOSE, purpose?.name)
        outState.putString(KEY_STEP, step?.name)
        outState.putBoolean(KEY_HINT, hintDue)
    }

    private fun leavePowerSaving() {
        memory.powerSavingShown = true
        advance()
    }

    private fun advance() {
        val current = purpose ?: return
        step = next(current, facts(), memory)
        if (step == null) {
            purpose = null
            onReady(current)
        }
    }

    companion object {
        private const val KEY_PURPOSE = "first.purpose"
        private const val KEY_STEP = "first.step"
        private const val KEY_HINT = "first.hint"

        fun next(purpose: FirstRunPurpose, facts: FirstRunFacts, memory: FirstRunMemory): FirstRunStep? = when {
            facts.access != LocationAccess.PRECISE -> FirstRunStep.LOCATION
            !facts.notifications && !memory.notificationsAsked -> FirstRunStep.NOTIFICATIONS
            purpose == FirstRunPurpose.RECORD && facts.powerSaving && !memory.powerSavingShown -> FirstRunStep.POWER_SAVING
            else -> null
        }
    }
}

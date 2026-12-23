package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.coordinates.CoordinateError
import de.ctreitges.locuscraft.coordinates.CoordinateParser
import de.ctreitges.locuscraft.coordinates.CoordinateResult
import de.ctreitges.locuscraft.track.GeoPoint

/** Was die Koordinaten-Leiste nach „Als Ziel“ meldet. */
enum class CoordinateNotice { NO_START }

/**
 * Koordinaten eingeben und „Standort teilen“: welcher Bildschirm offen ist, die Eingabe mit Fehler am Feld und der
 * gefundene Punkt (Markierung auf der Karte, Leiste mit „Als Start“/„Als Ziel“). Die Karte bewegt die Activity.
 * [onMarked]: Ein Ort wurde gewählt; seine Leiste bzw. der Planer soll jetzt zu sehen sein (map-screen.md §2.8).
 */
class CoordinatesController(private val onMarked: () -> Unit = {}) {
    /** Eingabe-Bildschirm offen. */
    var entering by mutableStateOf(false)
        private set
    var input by mutableStateOf("")
    var error by mutableStateOf<CoordinateError?>(null)
        private set

    /** Zuletzt gefundener Punkt; solange gesetzt, liegt die Koordinaten-Leiste statt Statuszeile bzw. Planer unten. */
    var target by mutableStateOf<GeoPoint?>(null)
        private set
    var notice by mutableStateOf<CoordinateNotice?>(null)
        private set

    /** Name des Punkts, wenn er aus der Ortssuche kommt; bei eingetippten Koordinaten `null`. */
    var label by mutableStateOf<String?>(null)
        private set

    /** Ziel, das im offenen Planer auf seinen Start wartet; dessen Leiste geht vor, der Marker bleibt stehen. */
    var held by mutableStateOf<GeoPoint?>(null)
        private set
    private var heldLabel: String? = null

    /**
     * So viele Schritte hatte der Plan, bevor das weggelegte Ziel mit dem Start hineinkam; es ist dann nur noch für
     * „Rückgängig“ gemerkt ([settleHeldTarget]). null = es wartet noch.
     */
    var heldTakenAt by mutableStateOf<Int?>(null)
    private val heldTaken: Boolean get() = heldTakenAt != null

    /** Ziel, das Messen oder Rundtour Platz macht ([stepAside]); der Marker bleibt stehen. */
    private var aside by mutableStateOf<GeoPoint?>(null)
    private var asideLabel: String? = null

    /** Was auf der Karte als Ziel markiert ist. */
    val marked: GeoPoint? get() = target ?: waiting ?: aside

    val markedLabel: String? get() = when {
        target != null -> label
        waiting != null -> heldLabel
        else -> asideLabel
    }

    private val waiting: GeoPoint? get() = held.takeUnless { heldTaken }

    /** Bildschirm „Mein Standort“ offen. */
    var sharing by mutableStateOf(false)
        private set

    fun openEntry() {
        entering = true
        error = null
    }

    fun closeEntry() {
        entering = false
        error = null
    }

    /** Fehler am Feld verschwindet beim Tippen; geprüft wird erst bei „Auf Karte zeigen“. */
    fun edit(text: String) {
        input = text
        error = null
    }

    /** Eingabe prüfen: gültig → Punkt merken und Eingabe schließen (Rückgabe für den Kamerasprung), sonst Fehler am Feld. */
    fun submit(): GeoPoint? = when (val result = CoordinateParser.parse(input)) {
        is CoordinateResult.Valid -> {
            target = result.point
            label = null
            notice = null
            entering = false
            onMarked()
            result.point
        }
        is CoordinateResult.Invalid -> {
            error = result.error
            null
        }
    }

    /** Treffer der Suche markieren, Leiste mit „Als Start“/„Als Ziel“; ohne Namen (Koordinate im Suchfeld) zeigt sie die Koordinaten. */
    fun showFound(point: GeoPoint, name: String?) {
        mark(point, name)
        onMarked()
    }

    private fun mark(point: GeoPoint, name: String?) {
        target = point
        label = name
        notice = null
    }

    /** Ein Treffer ging gleich als Ziel in den Planer; ein markiertes Ziel ist damit erledigt. */
    fun routed() {
        clearTarget()
        onMarked()
    }

    fun clearTarget() {
        target = null
        label = null
        notice = null
    }

    /** Ziel weglegen, bis der Planer einen Start hat. */
    fun holdTarget() {
        held = target
        heldLabel = label
        heldTakenAt = null
        clearTarget()
    }

    /** Planer beendet: Ein noch wartendes Ziel ist wieder markiert; ein inzwischen neu markiertes geht vor. */
    fun returnHeld() {
        if (target == null) waiting?.let { mark(it, heldLabel) }
        dropHeld()
    }

    fun dropHeld() {
        held = null
        heldLabel = null
        heldTakenAt = null
    }

    /** Messen oder Rundtour beginnt: Die Leiste gehört ihr, das Ziel kommt danach wieder ([comeBack]). */
    fun stepAside() {
        val point = target ?: waiting ?: return
        asideLabel = markedLabel
        aside = point
        clearTarget()
        if (!heldTaken) dropHeld()
    }

    /** Keine Arbeit ist mehr offen: Das Ziel ist wieder markiert; ein inzwischen neu markiertes geht vor. */
    fun comeBack() {
        val point = aside ?: return
        if (target == null) mark(point, asideLabel)
        dropAside()
    }

    private fun dropAside() {
        aside = null
        asideLabel = null
    }

    /** Navigation beginnt: Kein Ziel ist mehr markiert. Steckt es im weggelegten Plan, bleibt es für „Rückgängig“ gemerkt. */
    fun startNavigation() {
        clearTarget()
        dropAside()
        if (!heldTaken) dropHeld()
    }

    /** „Als Ziel“ ging nicht (kein Start): Leiste bleibt mit Hinweis. */
    fun noStart() {
        notice = CoordinateNotice.NO_START
    }

    /** Zurück gehört der Koordinaten-Ebene (Eingabe, „Mein Standort“, Leiste); [onTop] = nichts anderes liegt darüber. */
    fun handlesBack(onTop: Boolean): Boolean = onTop && (entering || sharing || target != null)

    fun openShare() {
        sharing = true
    }

    fun closeShare() {
        sharing = false
    }

    /** Eingabe, Fehler, offene Bildschirme, Punkt und Hinweis überstehen Drehen und Prozessende. */
    fun saveState(out: Bundle) {
        out.putBoolean(KEY_ENTERING, entering)
        out.putString(KEY_INPUT, input)
        out.putBoolean(KEY_SHARING, sharing)
        target?.let { out.putDoubleArray(KEY_TARGET, doubleArrayOf(it.lat, it.lon)) }
        out.putString(KEY_ERROR, error?.name)
        out.putString(KEY_NOTICE, notice?.name)
        out.putString(KEY_LABEL, label)
        // Nach dem Drehen beginnt „Rückgängig“ leer: Ein übernommenes Ziel wird dann nicht mehr gebraucht.
        held?.takeUnless { heldTaken }?.let {
            out.putDoubleArray(KEY_HELD, doubleArrayOf(it.lat, it.lon))
            out.putString(KEY_HELD_LABEL, heldLabel)
        }
        aside?.let {
            out.putDoubleArray(KEY_ASIDE, doubleArrayOf(it.lat, it.lon))
            out.putString(KEY_ASIDE_LABEL, asideLabel)
        }
    }

    fun restoreState(saved: Bundle?) {
        if (saved == null) return
        entering = saved.getBoolean(KEY_ENTERING)
        input = saved.getString(KEY_INPUT).orEmpty()
        sharing = saved.getBoolean(KEY_SHARING)
        target = saved.point(KEY_TARGET)
        held = saved.point(KEY_HELD)
        heldLabel = saved.getString(KEY_HELD_LABEL)
        aside = saved.point(KEY_ASIDE)
        asideLabel = saved.getString(KEY_ASIDE_LABEL)
        error = CoordinateError.entries.firstOrNull { it.name == saved.getString(KEY_ERROR) }
        notice = CoordinateNotice.entries.firstOrNull { it.name == saved.getString(KEY_NOTICE) }
        label = saved.getString(KEY_LABEL)?.takeIf { target != null }
    }

    private fun Bundle.point(key: String) = getDoubleArray(key)?.takeIf { it.size == 2 }?.let { GeoPoint(it[0], it[1]) }

    private companion object {
        const val KEY_ENTERING = "coordinates.entering"
        const val KEY_INPUT = "coordinates.input"
        const val KEY_SHARING = "coordinates.sharing"
        const val KEY_TARGET = "coordinates.target"
        const val KEY_ERROR = "coordinates.error"
        const val KEY_NOTICE = "coordinates.notice"
        const val KEY_LABEL = "coordinates.label"
        const val KEY_HELD = "coordinates.held"
        const val KEY_HELD_LABEL = "coordinates.heldLabel"
        const val KEY_ASIDE = "coordinates.aside"
        const val KEY_ASIDE_LABEL = "coordinates.asideLabel"
    }
}

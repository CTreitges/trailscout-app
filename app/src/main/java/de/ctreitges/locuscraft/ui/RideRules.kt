package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.compass.Compass
import de.ctreitges.locuscraft.guide.NavFormat
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.track.Measure
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/** Felder der großen Anzeige, in der Reihenfolge auf dem Bildschirm. */
enum class RideField { SPEED, DISTANCE, REMAINING, TIME, ARRIVAL, ALTITUDE, ASCENT, CLOCK }

/** Ein Feld: [number] groß, null = unbekannt; [unit] steht in der Überschrift, damit die Zahl groß bleibt. */
data class RideValue(val field: RideField, val number: String?, val unit: String? = null)

/** Der eine Hinweis über den Feldern. */
sealed interface RideNotice {
    data class Problem(val problem: RecordingProblem) : RideNotice
    data object NoPermission : RideNotice
    data object LocationOff : RideNotice

    /** Nur der ungefähre Standort ist erlaubt: Android liefert ihn selten und ohne Tempo. */
    data object ApproximateOnly : RideNotice
    data object Searching : RideNotice

    /** Die Position ist frisch, aber ohne Tempo der letzten 30 s (etwa WLAN statt GPS). */
    data object NoSpeed : RideNotice
    data class Arrived(val isTrack: Boolean) : RideNotice
    data class OffRoute(val view: GuidanceView) : RideNotice
    data object Paused : RideNotice
}

/** Woraus die große Anzeige entsteht. [fix] = letzte Position, [fixAgeMs] = ihr Alter; ob sie noch gilt, entscheidet [RideRules]. */
data class RideInput(
    val nowMillis: Long,
    val recording: RecordingUi,
    val ascentM: Double?,
    val fix: CompassFix?,
    val fixAgeMs: Long?,
    val navigation: NavState?,
    val access: LocationAccess = LocationAccess.PRECISE,
    val locationOn: Boolean = true,
    /** Erlaubnis schon abgelehnt, siehe [permissionHelp]. */
    val denied: Boolean = false,
)

/** Was auf der großen Anzeige steht; ohne Android. */
object RideRules {
    /** Höchstens sechs Felder. Bei Navigation stehen Rest und Ankunft an der Stelle von Strecke und Zeit. */
    fun values(input: RideInput, zone: ZoneId = ZoneId.systemDefault()): List<RideValue> {
        val live = (input.recording as? RecordingUi.Active)?.values
        val guidance = input.navigation?.view?.takeUnless { it.finished }
        val fix = input.fix?.takeIf { fresh(input) }
        // Ohne frische Position sind Rest und Ankunft unbekannt; die Ankunft wanderte sonst mit der Uhr weiter.
        val current = guidance?.takeIf { guided(input) }
        val arrival = current?.remainingS?.let { LiveFormat.time(input.nowMillis + (it * 1000).toLong(), zone) }
        return listOfNotNull(
            RideValue(RideField.SPEED, LiveSpeed.number(fix?.speedMps), "km/h"),
            when {
                current != null -> measured(RideField.REMAINING, NavFormat.remaining(current.remainingM, null))
                guidance != null -> RideValue(RideField.REMAINING, null, "km")
                live != null -> measured(RideField.DISTANCE, LiveFormat.distance(live.distanceM))
                else -> null
            },
            when {
                guidance?.remainingS != null -> RideValue(RideField.ARRIVAL, arrival)
                live != null -> RideValue(RideField.TIME, hours(live.durationMillis), "Std.")
                else -> null
            },
            RideValue(RideField.ALTITUDE, Compass.altitude(fix?.altitudeM)?.substringBefore(' '), "m"),
            live?.let { RideValue(RideField.ASCENT, input.ascentM?.roundToInt()?.toString(), "m") },
            RideValue(RideField.CLOCK, LiveFormat.time(input.nowMillis, zone)),
        )
    }

    /** Was gerade falsche oder fehlende Werte erklärt, geht vor; die bloße Warnung „wenig Platz“ steht hinten an. */
    fun notice(input: RideInput): RideNotice? {
        val active = input.recording as? RecordingUi.Active
        val problem = active?.problem
        val view = input.navigation?.view
        return when {
            problem != null && problem != RecordingProblem.STORAGE_LOW -> RideNotice.Problem(problem)
            input.access == LocationAccess.NONE -> RideNotice.NoPermission
            !input.locationOn -> RideNotice.LocationOff
            input.access == LocationAccess.APPROXIMATE -> RideNotice.ApproximateOnly
            view?.finished == true -> RideNotice.Arrived(view.isTrack)
            !fresh(input) || (view != null && !guided(input)) -> RideNotice.Searching
            view != null && (view.off || view.rerouting) -> RideNotice.OffRoute(view)
            LiveSpeed.number(input.fix?.speedMps) == null -> RideNotice.NoSpeed
            active?.paused == true -> RideNotice.Paused
            problem != null -> RideNotice.Problem(problem)
            else -> null
        }
    }

    /** Immer die kurze Frist, auch bei „ungefähr“: Die lange der Karte passt zum Ort, nicht zu Tempo und Höhe. */
    private fun fresh(input: RideInput): Boolean =
        input.fix != null && input.fixAgeMs != null && input.fixAgeMs <= LocationState.STALE_AFTER_MS

    /** Rest und Ankunft gelten nur, solange auch die Navigation selbst Positionen bekommt. */
    private fun guided(input: RideInput): Boolean =
        fresh(input) && input.navigation?.let { !it.noGps && !it.view.waitingForFix } == true

    /** „1:05“: Sekunden kosten nur Platz und Ruhe. */
    private fun hours(millis: Long): String {
        val minutes = millis / 60_000
        return String.format(Locale.GERMANY, "%d:%02d", minutes / 60, minutes % 60)
    }

    /** „2,35 km“ → Zahl und Einheit getrennt. */
    private fun measured(field: RideField, text: String) = RideValue(field, text.substringBeforeLast(Measure.SPACE), text.substringAfterLast(Measure.SPACE))
}

package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.AppInfo
import de.ctreitges.locuscraft.BuildConfig
import de.ctreitges.locuscraft.NetworkState
import de.ctreitges.locuscraft.map.MapManager
import de.ctreitges.locuscraft.weather.ApproxPlace
import de.ctreitges.locuscraft.weather.BrightSkyClient
import de.ctreitges.locuscraft.weather.WeatherError
import de.ctreitges.locuscraft.weather.WeatherReport
import de.ctreitges.locuscraft.weather.WeatherRepository
import de.ctreitges.locuscraft.weather.WeatherStore
import de.ctreitges.locuscraft.weather.WeatherUpdate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant

/**
 * Wetterseite: offen, Gegend, letzte Antwort und Ausgang des letzten Abrufs. Öffnen liest nur die gespeicherte Antwort;
 * ins Netz geht allein [fetch], also „Wetter holen“ (Bedrohungsmodell W9). Eine Instanz je App-Prozess ([get]): Drehen
 * bricht einen Abruf nicht ab, und keine zweite Instanz liest währenddessen einen älteren Stand von der Platte.
 */
class WeatherController(
    private val scope: CoroutineScope,
    private val last: () -> WeatherReport?,
    private val refresh: (ApproxPlace) -> WeatherUpdate,
    private val online: () -> Boolean,
    private val attempts: WeatherAttempts,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Instant = Instant::now,
) {
    var isOpen by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set

    /** Gegend, die auf der Seite steht und die [fetch] verschickt; [look] führt sie nach. `null` = nicht bekannt. */
    var spot by mutableStateOf<WeatherSpot?>(null)
        private set

    /** Kann zu einer anderen Gegend gehören als [spot], siehe [isElsewhere]. */
    var report by mutableStateOf<WeatherReport?>(null)
        private set

    /** „Wetter holen“ ohne Standort und ohne Karte. */
    var placeMissing by mutableStateOf(false)
        private set

    /** Fehlversuche je Gegend; `null` = noch nicht gelesen. */
    private var failures by mutableStateOf<List<WeatherAttempt>?>(null)

    /** Die gezeigte Antwort gilt für eine andere Gegend als [spot]. */
    val isElsewhere: Boolean get() = report.let { r -> r != null && spot.let { it != null && it.place != r.place } }

    /** Die gezeigte Antwort gilt dort, wo der Nutzer gerade ist. Nur dann darf „keine Warnung“ dastehen (W5). */
    val isHere: Boolean get() = report.let { r -> r != null && spot == WeatherSpot(r.place, SpotSource.LOCATION) }

    /** Der letzte Abruf für die jetzige Gegend, wenn er ganz oder zum Teil scheiterte; bleibt auch nach Abrufen anderswo. */
    val lastAttempt: WeatherAttempt? get() = failures?.find { it.place == spot?.place && it.isCurrent(now()) }

    fun open(here: WeatherSpot?) {
        placeMissing = false
        spot = here
        isOpen = true
        loadStored()
    }

    /** Ein laufender Abruf darf zu Ende gehen; sein Ergebnis steht beim nächsten Öffnen da. */
    fun close() {
        isOpen = false
    }

    /**
     * Gegend nachführen, solange die Seite sichtbar ist, auch während eines Abrufs: Dessen Antwort gehört dann zu einer
     * anderen Gegend ([isElsewhere]). Auch „nicht bekannt“ wird übernommen, sonst gälte die alte Gegend weiter als „hier“.
     */
    fun look(here: WeatherSpot?) {
        spot = here
        if (here != null) placeMissing = false
    }

    /** Holt das Wetter für genau die Gegend, die auf der Seite steht. */
    fun fetch() {
        if (loading) return
        val target = spot
        placeMissing = target == null
        if (target == null) return
        loading = true
        scope.launch {
            try {
                val (update, failed) = withContext(io) { refresh(target.place).let { it to attempts.add(attempt(it)) } }
                failures = failed
                show(update)
            } finally {
                loading = false
            }
        }
    }

    private fun show(update: WeatherUpdate) {
        val old = report
        val new = update.report
        report = when {
            // Beide Teile fehlen: Gespeichertes für die gefragte Gegend geht vor, sonst bleibt stehen, was da steht.
            update.forecastError != null && update.alertsError != null ->
                if (old == null || (old.place != update.requested && new?.place == update.requested)) new else old
            new == null -> old
            // Ließ sich eine Antwort nicht speichern (Speicher voll), steht sie nur noch hier.
            old != null && old.place == new.place -> new.copy(forecast = new.forecast ?: old.forecast, alerts = new.alerts ?: old.alerts)
            else -> new
        }
    }

    private fun attempt(update: WeatherUpdate) =
        WeatherAttempt(update.requested, now(), update.forecastError?.let(::problem), update.alertsError?.let(::problem))

    private fun problem(error: WeatherError): WeatherProblem = when (error) {
        is WeatherError.NoConnection -> if (online()) WeatherProblem.FAILED else WeatherProblem.NO_CONNECTION
        is WeatherError.Timeout -> if (online()) WeatherProblem.SLOW else WeatherProblem.NO_CONNECTION
        is WeatherError.ServerError, is WeatherError.BadResponse -> WeatherProblem.FAILED
        WeatherError.NotCovered -> WeatherProblem.NOT_COVERED
    }

    private fun loadStored() {
        if (report != null) return
        scope.launch {
            val (stored, failed) = withContext(io) { last() to attempts.current() }
            // Ein Abruf kann inzwischen schneller gewesen sein.
            if (failures == null) failures = failed
            if (report == null) report = stored
        }
    }

    /** Antwort und Fehlversuche liegen auf der Platte, die jetzige Gegend liest die Seite neu ([look]). */
    fun saveState(out: Bundle) {
        out.putBoolean(KEY_OPEN, isOpen)
    }

    /** [saved] `null` = neu gestartet: Die Karte ist dran, auch wenn der Prozess (z. B. durch eine Aufzeichnung) noch lebte. */
    fun restoreState(saved: Bundle?) {
        isOpen = saved?.getBoolean(KEY_OPEN) == true
        if (isOpen) loadStored()
    }

    companion object {
        private const val KEY_OPEN = "weather.open"

        private var instance: WeatherController? = null

        /** Nur vom UI-Thread. */
        fun get(context: Context): WeatherController = instance ?: run {
            val app = context.applicationContext
            val client = BrightSkyClient("${AppInfo.NAME}/${BuildConfig.VERSION_NAME}")
            val dir = File(app.filesDir, "weather")
            val repository = WeatherRepository(client, WeatherStore(dir))
            WeatherController(
                MapManager.processScope, repository::last, repository::refresh,
                online = { NetworkState.isOnline(app) },
                attempts = WeatherAttempts(File(dir, "attempts.txt")),
            ).also { instance = it }
        }
    }
}

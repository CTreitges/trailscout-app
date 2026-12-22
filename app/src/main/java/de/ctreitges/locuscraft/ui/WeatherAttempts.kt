package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.weather.ApproxPlace
import de.ctreitges.locuscraft.weather.WeatherSummary
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.Instant

/** Warum ein Teil des letzten Abrufs fehlt, so wie es der Nutzer lesen kann. */
enum class WeatherProblem { NO_CONNECTION, SLOW, FAILED, NOT_COVERED }

/** Ausgang des letzten Abrufs für [place]; `null` = dieser Teil kam an. */
data class WeatherAttempt(val place: ApproxPlace, val at: Instant, val forecast: WeatherProblem?, val alerts: WeatherProblem?) {
    /**
     * Ein Fehlversuch zählt so lange, wie „keine Warnung“ stehen darf: Diese Antwort ist immer älter als er, steht also
     * nie ohne ihn da (W5). Danach wäre etwa „Keine Internetverbindung“ von gestern falsch.
     */
    fun isCurrent(now: Instant): Boolean = Duration.between(at, now) in Duration.ZERO..WeatherSummary.FRESH
}

/**
 * Fehlversuche je Gegend, in [file] auch über einen Neustart hinweg; nur gerundete Orte (W6),
 * älter als eine Stunde werden sie beim nächsten Lesen gelöscht.
 * Liest und schreibt die Platte, also im Hintergrund aufrufen.
 */
class WeatherAttempts(private val file: File, private val now: () -> Instant = Instant::now) {
    private var known: List<WeatherAttempt>? = null

    /** Abgelaufenes verschwindet dabei auch von der Platte: Die Orte sollen dort nicht liegen bleiben. */
    @Synchronized
    fun current(): List<WeatherAttempt> {
        val before = known ?: read()
        val valid = before.filter { it.isCurrent(now()) }
        known = valid
        if (valid.size < before.size) write(valid)
        return valid
    }

    /** Ersetzt den letzten Ausgang für dieselbe Gegend; kam alles an, bleibt für sie nichts stehen. */
    @Synchronized
    fun add(attempt: WeatherAttempt): List<WeatherAttempt> {
        val failed = attempt.forecast != null || attempt.alerts != null
        val all = current().filter { it.place != attempt.place } + listOfNotNull(attempt.takeIf { failed })
        known = all
        write(all)
        return all
    }

    private fun write(all: List<WeatherAttempt>) {
        val temp = File(file.path + ".part")
        try {
            Files.createDirectories(file.absoluteFile.parentFile!!.toPath())
            temp.writeText(all.joinToString("\n") { "${it.place.latTenths} ${it.place.lonTenths} ${it.at.toEpochMilli()} ${it.forecast?.name} ${it.alerts?.name}" })
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: IOException) { // Speicher voll: gilt dann nur, solange die App läuft
            temp.delete()
        }
    }

    private fun read(): List<WeatherAttempt> = try {
        if (file.isFile) file.readLines().filter { it.isNotBlank() }.map(::parse) else emptyList()
    } catch (_: Exception) { // beschädigte Datei = keine bekannten Fehlversuche
        emptyList()
    }

    private fun parse(line: String): WeatherAttempt {
        val (lat, lon, at, forecast, alerts) = line.split(' ')
        fun problem(name: String) = WeatherProblem.entries.find { it.name == name }
        return WeatherAttempt(ApproxPlace(lat.toInt(), lon.toInt()), Instant.ofEpochMilli(at.toLong()), problem(forecast), problem(alerts))
    }
}

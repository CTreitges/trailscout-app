package de.ctreitges.locuscraft.weather

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant

/**
 * Letzte Antwort je Teil als Datei im privaten App-Ordner [dir] (Bedrohungsmodell W6): erste Zeile gerundeter Ort und
 * Abrufzeit, danach der Originaltext. Beim Lesen läuft derselbe Parser wie beim Abruf.
 */
class WeatherStore(private val dir: File) {
    enum class Part(val fileName: String) { FORECAST("forecast.txt"), ALERTS("alerts.txt") }

    /** Es gab eine neuere Warnantwort als die gespeicherte; hilft, wenn sich die alte Datei nicht entwerten lässt. */
    @Volatile
    private var alertsOutdated = false

    /**
     * `false`, wenn das Speichern scheitert (z. B. Speicher voll). Eine alte Vorhersage bleibt dann stehen, alte
     * Warnungen nicht: Sie werden vor dem Schreiben entwertet, sonst stünde nach einem Neustart „keine Warnung“ da (W5).
     */
    fun save(part: Part, place: ApproxPlace, at: Instant, body: String): Boolean {
        val temp = File(dir, part.fileName + ".part")
        if (part == Part.ALERTS) {
            alertsOutdated = true
            discard(File(dir, part.fileName))
        }
        return try {
            Files.createDirectories(dir.toPath())
            temp.writeText("$VERSION ${place.latTenths} ${place.lonTenths} ${at.toEpochMilli()}\n$body")
            Files.move(temp.toPath(), File(dir, part.fileName).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            if (part == Part.ALERTS) alertsOutdated = false
            true
        } catch (_: IOException) {
            temp.delete()
            false
        }
    }

    /** Löscht [file]; geht das nicht, wird sie geleert. Eine leere Datei gilt beim Lesen als keine Antwort. */
    private fun discard(file: File) {
        if (file.delete() || !file.exists()) return
        try {
            file.writeText("")
        } catch (_: IOException) { // weder löschbar noch beschreibbar: Es bleibt nur alertsOutdated (Grenze in W5)
        }
    }

    /** Teile verschiedener Orte werden nie gemischt (W7): Es gilt der Ort der neueren Antwort oder allein [only]. */
    fun load(only: ApproxPlace? = null): WeatherReport? {
        val forecast = read(Part.FORECAST, BrightSkyParser::forecast)
        val alerts = if (alertsOutdated) null else read(Part.ALERTS, BrightSkyParser::alerts)
        val place = listOfNotNull(forecast, alerts).filter { only == null || it.first == only }.maxByOrNull { it.second.at }?.first ?: return null
        return WeatherReport(
            place,
            forecast?.takeIf { it.first == place }?.second,
            alerts?.takeIf { it.first == place }?.second,
        )
    }

    private fun <T> read(part: Part, parse: (String) -> T): Pair<ApproxPlace, Fetched<T>>? = try {
        val file = File(dir, part.fileName)
        if (!file.isFile || file.length() > BrightSkyClient.MAX_BYTES + HEADER_BYTES) {
            null
        } else {
            val text = file.readText()
            val (version, lat, lon, at) = text.substringBefore('\n').split(' ')
            require(version == VERSION)
            ApproxPlace(lat.toInt(), lon.toInt()) to Fetched(parse(text.substringAfter('\n')), Instant.ofEpochMilli(at.toLong()))
        }
    } catch (_: Exception) { // beschädigte Datei = keine Antwort; der nächste Abruf ersetzt sie
        null
    }

    private companion object {
        const val VERSION = "v1"
        const val HEADER_BYTES = 100
    }
}

/**
 * Ergebnis eines Abrufs. [report] enthält auch ältere gespeicherte Teile, wenn ein Teil nicht ankam. Scheitern beide,
 * kann [report] zu einem anderen Ort gehören als [requested].
 */
data class WeatherUpdate(
    val requested: ApproxPlace,
    val report: WeatherReport?,
    val forecastError: WeatherError?,
    val alertsError: WeatherError?,
)

/** Holt Wetter und Warnungen auf Anforderung und hält die letzte Antwort offline bereit. Blockiert; im Hintergrund aufrufen. */
class WeatherRepository(
    private val client: BrightSkyClient,
    private val store: WeatherStore,
    private val now: () -> Instant = Instant::now,
) {
    /** Letzte Antwort ohne Netz. */
    fun last(): WeatherReport? = store.load()

    /** Für den Standort zuerst [ApproxPlace.of] aufrufen; der genaue Wert kommt nie bis hierher (W1). */
    @Synchronized
    fun refresh(place: ApproxPlace): WeatherUpdate {
        val at = now()
        val old = store.load()
        val forecast = client.forecast(place, at.atZone(GERMAN_TIME).toLocalDate())
        val alerts = client.alerts(place)
        val newForecast = keep(WeatherStore.Part.FORECAST, place, at, forecast)
        val newAlerts = keep(WeatherStore.Part.ALERTS, place, at, alerts)
        val same = old?.takeIf { it.place == place }
        val report = when {
            // Auch ohne Netz: Eine Warnung für diese Gegend geht vor der neueren Antwort von anderswo (W5).
            newForecast == null && newAlerts == null -> store.load(place) ?: old
            else -> {
                // Nach einem Abruf anderswo passt [old] nicht zum Ort, eine gespeicherte Warnung von hier liegt aber noch da (W5).
                val stored = store.load()?.takeIf { it.place == place }
                WeatherReport(place, newForecast ?: same?.forecast ?: stored?.forecast, newAlerts ?: same?.alerts ?: stored?.alerts)
            }
        }
        return WeatherUpdate(place, report, (forecast as? WeatherAnswer.Failed)?.error, (alerts as? WeatherAnswer.Failed)?.error)
    }

    private fun <T> keep(part: WeatherStore.Part, place: ApproxPlace, at: Instant, answer: WeatherAnswer<T>): Fetched<T>? {
        if (answer !is WeatherAnswer.Ok) return null
        store.save(part, place, at, answer.body)
        return Fetched(answer.value, at)
    }
}

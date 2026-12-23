package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.weather.ApproxPlace

/** Woher die Gegend der Wetterseite kommt. Nur [LOCATION] heißt „hier“. */
enum class SpotSource { LOCATION, OLD_LOCATION, MAP }

/** Gegend, für die „Wetter holen“ das Wetter holt. */
data class WeatherSpot(val place: ApproxPlace, val source: SpotSource) {
    companion object {
        /**
         * So lange gilt eine genaue Position als „hier“. Länger als beim Pfeil (30 s), damit die Seite im Haus nicht
         * flackert. Selbst mit 130 km/h sind es in dieser Zeit rund 4 km, etwa so viel wie die Rundung auf 0,1° ohnehin.
         */
        const val MAX_AGE_MS = 2 * 60_000L

        /** Bei „ungefähr“ liefert Android nur etwa alle 10 min eine Position; mit 2 min wäre der Ort fast nie bekannt. */
        const val MAX_AGE_APPROXIMATE_MS = LocationState.STALE_AFTER_APPROXIMATE_MS

        /**
         * Standort vor Kartenmitte. [ageMs] ist das Alter von [location]; ein unbekanntes oder negatives Alter zählt als alt.
         * `null`: weder Standort noch Karte.
         */
        fun of(location: ApproxPlace?, ageMs: Long?, approximate: Boolean, mapCenter: ApproxPlace?): WeatherSpot? {
            return when {
                location != null -> WeatherSpot(location, if (isOld(ageMs, approximate)) SpotSource.OLD_LOCATION else SpotSource.LOCATION)
                mapCenter != null -> WeatherSpot(mapCenter, SpotSource.MAP)
                else -> null
            }
        }

        /** Dieselbe Altersregel für „In der Nähe“ und den Start einer Route ([StartHint]). */
        fun isOld(ageMs: Long?, approximate: Boolean): Boolean =
            ageMs == null || ageMs !in 0..(if (approximate) MAX_AGE_APPROXIMATE_MS else MAX_AGE_MS)
    }
}

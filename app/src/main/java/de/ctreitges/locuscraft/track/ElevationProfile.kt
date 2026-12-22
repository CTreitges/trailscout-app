package de.ctreitges.locuscraft.track

import kotlin.math.max

/** Ein Trackpunkt für das Höhenprofil; [altitudeM] null = ohne Höhe (Import ohne `ele`, GPS ohne Höhe). */
data class ElevationSample(val lat: Double, val lon: Double, val altitudeM: Double?, val segment: Int = 0)

/** Eine Stelle im Profil: Weg ab Start (ohne Pausen-Wege), geglättete Höhe, Lage auf der Karte. */
data class ProfilePoint(val distanceM: Double, val altitudeM: Double, val position: GeoPoint)

/**
 * Höhenprofil eines Tracks aus den aufgezeichneten Höhen (ohne Höhenmodell). [points] sind geglättet und nach
 * [ProfilePoint.distanceM] aufsteigend; Auf-/Abstieg, höchster und tiefster Punkt stammen aus derselben Kurve.
 */
data class ElevationProfile(
    val points: List<ProfilePoint>,
    val lengthM: Double,
    val ascentM: Double,
    val descentM: Double,
    val highest: ProfilePoint,
    val lowest: ProfilePoint,
) {
    /** Stelle, die dem Weg [distanceM] am nächsten liegt (Antippen im Profil). */
    fun nearest(distanceM: Double): ProfilePoint {
        var lo = 0
        var hi = points.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (points[mid].distanceM < distanceM) lo = mid + 1 else hi = mid
        }
        val before = points.getOrNull(lo - 1)
        return if (before != null && distanceM - before.distanceM <= points[lo].distanceM - distanceM) before else points[lo]
    }

    /**
     * Höchstens 2 × [buckets] Punkte zum Zeichnen: je gleich langem Wegstück der tiefste und der höchste in
     * Wegreihenfolge — so bleiben Gipfel und Täler auch bei 100 000 Trackpunkten sichtbar.
     */
    fun forDrawing(buckets: Int = DRAW_BUCKETS): List<ProfilePoint> {
        if (points.size <= 2 * buckets + 2 || lengthM <= 0.0) return points
        val result = ArrayList<ProfilePoint>(2 * buckets + 2)
        result += points.first() // Review PR #27: Kurve beginnt und endet immer am Rand
        var i = 0
        for (b in 0 until buckets) {
            val end = if (b == buckets - 1) Double.MAX_VALUE else lengthM * (b + 1) / buckets
            var lowest: ProfilePoint? = null
            var highest: ProfilePoint? = null
            while (i < points.size && points[i].distanceM <= end) {
                val p = points[i++]
                if (lowest == null || p.altitudeM < lowest.altitudeM) lowest = p
                if (highest == null || p.altitudeM > highest.altitudeM) highest = p
            }
            if (lowest == null || highest == null) continue
            if (lowest === highest) result += lowest
            else if (lowest.distanceM <= highest.distanceM) { result += lowest; result += highest }
            else { result += highest; result += lowest }
        }
        result += points.last()
        return result
    }

    companion object {
        const val DRAW_BUCKETS = 300
    }
}

/**
 * Höhenprofil ohne Android. GPS-Höhen schwanken um einige Meter; ungeglättet summiert jedes Zittern zum Aufstieg.
 * Darum zwei Schritte je Abschnitt (Pausen trennen, wie bei der Strecke):
 * 1. gleitender Mittelwert über [SMOOTH_WINDOW_M] Weg (± die Hälfte um jeden Punkt), unabhängig vom Punktabstand;
 * 2. Auf-/Abstieg erst zählen, wenn sich die geglättete Höhe seit dem letzten gezählten Stand um [THRESHOLD_M]
 *    geändert hat (Hysterese). Höhenwechsel während einer Pause (z. B. Seilbahn) zählt nicht.
 */
object Elevation {
    const val SMOOTH_WINDOW_M = 50.0
    const val THRESHOLD_M = 3.0

    /** null, wenn weniger als zwei Punkte eine Höhe haben — dann zeigt die App einen Hinweis statt eines Profils. */
    fun profile(samples: List<ElevationSample>): ElevationProfile? {
        if (samples.count { it.altitudeM != null } < 2) return null
        val points = ArrayList<ProfilePoint>()
        val climb = Climb()
        var offset = 0.0
        var lastHeight: Double? = null
        for (segment in segments(samples)) {
            val distances = cumulative(segment, offset)
            offset = distances.last()
            val withHeight = segment.indices.filter { segment[it].altitudeM != null }
            if (withHeight.isEmpty()) continue
            val smoothed = smooth(withHeight.map { distances[it] }, withHeight.map { segment[it].altitudeM!! })
            withHeight.forEachIndexed { k, i ->
                points += ProfilePoint(distances[i], smoothed[k], GeoPoint(segment[i].lat, segment[i].lon))
            }
            // Review PR #27: Bezugshöhe um den Sprung in der Pause verschieben statt neu anfangen — der Sprung zählt
            // nicht, der noch nicht gezählte Rest unter der Schwelle geht aber nicht bei jeder Pause verloren.
            lastHeight?.let { climb.shift(smoothed.first() - it) }
            smoothed.forEach(climb::add)
            lastHeight = smoothed.last()
        }
        return ElevationProfile(
            points = points,
            lengthM = offset,
            ascentM = climb.up,
            descentM = climb.down,
            highest = points.maxBy { it.altitudeM },
            lowest = points.minBy { it.altitudeM },
        )
    }

    /** Aufeinanderfolgende Punkte mit gleichem Abschnitt (wie `LiveValues.segments`). */
    private fun segments(samples: List<ElevationSample>): List<List<ElevationSample>> {
        val result = mutableListOf<MutableList<ElevationSample>>()
        for (s in samples) {
            val current = result.lastOrNull()
            if (current == null || current.last().segment != s.segment) result += mutableListOf(s) else current += s
        }
        return result
    }

    private fun cumulative(segment: List<ElevationSample>, start: Double): DoubleArray {
        val d = DoubleArray(segment.size)
        d[0] = start
        for (i in 1 until segment.size) {
            val a = segment[i - 1]
            val b = segment[i]
            d[i] = d[i - 1] + TrackStats.distanceMeters(GeoPoint(a.lat, a.lon), GeoPoint(b.lat, b.lon))
        }
        return d
    }

    /** Mittelwert aller Höhen im Fenster ±[SMOOTH_WINDOW_M]/2 um jeden Punkt; zwei Zeiger, also O(n). */
    internal fun smooth(distances: List<Double>, heights: List<Double>): List<Double> {
        val half = SMOOTH_WINDOW_M / 2
        val out = ArrayList<Double>(heights.size)
        var from = 0
        var to = 0
        var sum = 0.0
        for (i in heights.indices) {
            while (to < heights.size && distances[to] <= distances[i] + half) sum += heights[to++]
            while (distances[from] < distances[i] - half) sum -= heights[from++]
            out += sum / (to - from)
        }
        return out
    }

    /** Hysterese: zählt erst, wenn die Höhe seit dem letzten gezählten Stand [ref] um [THRESHOLD_M] abweicht. */
    private class Climb {
        var up = 0.0
        var down = 0.0
        private var ref: Double? = null

        fun add(h: Double) {
            val r = ref ?: run { ref = h; return }
            val diff = h - r
            if (diff >= THRESHOLD_M) { up += diff; ref = h }
            else if (-diff >= THRESHOLD_M) { down -= diff; ref = h }
        }

        fun shift(by: Double) {
            ref = ref?.plus(by)
        }
    }

    /** Höhenspanne für die Achse: mindestens [minSpanM], damit ein flacher Track nicht wie ein Gebirge aussieht. */
    fun axis(profile: ElevationProfile, minSpanM: Double = 50.0): Pair<Double, Double> {
        val low = profile.lowest.altitudeM
        val high = profile.highest.altitudeM
        val pad = max(0.0, minSpanM - (high - low)) / 2
        return low - pad to high + pad
    }
}

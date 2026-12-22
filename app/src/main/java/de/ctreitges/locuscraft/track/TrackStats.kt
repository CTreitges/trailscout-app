package de.ctreitges.locuscraft.track

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Geografischer Punkt in Grad (WGS84). */
data class GeoPoint(val lat: Double, val lon: Double)

/** Kennzahlen eines Tracks aus seinen Punkten; reine Kotlin-Logik, ohne Android. */
object TrackStats {
    /** Mittlerer Erdradius nach IUGG in Metern. */
    private const val EARTH_RADIUS_M = 6_371_008.8

    /** Großkreisentfernung zweier Punkte (Haversine) in Metern. */
    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(h))
    }

    /** Länge eines Tracks: Summe der Abstände aufeinanderfolgender Punkte; unter zwei Punkten 0. */
    fun lengthMeters(points: List<GeoPoint>): Double =
        points.zipWithNext { a, b -> distanceMeters(a, b) }.sum()
}

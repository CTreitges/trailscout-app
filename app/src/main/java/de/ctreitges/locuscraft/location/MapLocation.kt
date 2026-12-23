package de.ctreitges.locuscraft.location

import android.location.Location
import de.ctreitges.locuscraft.map.CourseFix
import de.ctreitges.locuscraft.map.MapRotation
import de.ctreitges.locuscraft.map.RotationMode
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Standort auf der Karte: Pfeil mit Blickrichtung und Genauigkeitskreis, grau nach [LocationState.STALE_AFTER_MS] ohne
 * neue Position, dazu Folgen und Kartendrehung (F12, Regeln in [MapRotation]). Die Umsetzung gehört zum Kartenmotor
 * (`map/maplibre/MapLibreLocation`); Erlaubnis, Banner und das erste Folgen regelt [LocationController].
 */
interface MapLocation {
    /** Drehmodus; ändern über [setRotation] (Blatt „Kartendrehung“) oder die Zwei-Finger-Drehung. */
    val rotation: RotationMode

    /** Die Karte ist geladen und der Pfeil kann eingeschaltet werden. */
    val isAttached: Boolean

    /** Einmal beim Start: Drehmodus von vorher und die Rückmeldungen bei Änderung von Drehmodus und Folgen. */
    fun connect(rotation: RotationMode, onRotationChanged: (RotationMode) -> Unit, onFollowingChanged: (Boolean) -> Unit)

    /**
     * Nur mit erteilter Erlaubnis einschalten; ohne Erlaubnis wirft der Standortdienst eine SecurityException.
     * [staleAfterMs]: nach dieser Zeit ohne neue Position wird der Pfeil grau (bei „ungefähr“ länger).
     */
    fun setEnabled(enabled: Boolean, staleAfterMs: Long)

    /** App sichtbar (onStart) bzw. nicht mehr (onStop): GPS-Kurs nur im Vordergrund mitlesen. */
    fun setStarted(started: Boolean)

    /**
     * Karte folgt dem Standort, ohne Neigung; weit herausgezoomt wird auf Wanderansicht gezoomt. Die Drehung richtet sich
     * nach [rotation]: Norden oben → 0°, Fahrtrichtung/Kompass → die Karte dreht mit, frei gedreht → bleibt.
     */
    fun follow()

    /**
     * Drehmodus aus dem Blatt „Kartendrehung“, auch wenn er schon gilt. Folgt die Karte nicht, dreht „Norden oben“ sie zurück, und
     * „Fahrtrichtung“/„Kompass“ schalten das Folgen ein (sonst geschähe nichts Sichtbares — Entscheidungs-Log 02.12.).
     */
    fun setRotation(mode: RotationMode)

    /**
     * Die App hat die Karte auf 0° gesetzt (Kartenwechsel springt aufs Kartengebiet): aus „frei gedreht“ wird
     * „Norden oben“, sonst zeigte der Knopf etwas anderes als die Karte (Review PR #28).
     */
    fun onCameraNorthUp()

    /** Folgen beenden, z. B. bevor die Karte einen Track oder Punkt aus der Bibliothek zeigt. */
    fun stopFollowing()

    /** `elapsedRealtimeNanos` der letzten Position oder null ohne Position. */
    fun lastFixNanos(): Long?

    /** Letzte Position oder null ohne Position. */
    fun lastPosition(): GeoPoint?

    /** Letzte Android-Position mit Tempo und Höhe (Kompass-Bildschirm), oder null ohne Position. */
    fun lastLocation(): Location?

    /** Letzte Position mit Genauigkeit und Uhrzeit der Messung fürs Teilen, oder null ohne Position. */
    fun lastFix(): LocationFix?

    companion object {
        /** Android-Position für den Kurs; Tempo und Kurs nur, wenn der Empfänger sie liefert (Mock-GPS: nicht). */
        fun Location.toCourseFix(): CourseFix = CourseFix(
            point = GeoPoint(latitude, longitude),
            timeMs = elapsedRealtimeNanos / 1_000_000,
            accuracyM = if (hasAccuracy()) accuracy else null,
            speedMps = if (hasSpeed()) speed else null,
            bearingDeg = if (hasBearing()) bearing else null,
        )
    }
}

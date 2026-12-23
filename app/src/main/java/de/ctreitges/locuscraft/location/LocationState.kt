package de.ctreitges.locuscraft.location

/** Was die App vom Standort sehen darf. */
enum class LocationAccess { PRECISE, APPROXIMATE, NONE }

/** Wie frisch die letzte Position ist. */
enum class FixState { NONE, FRESH, STALE }

/** Hinweis oben auf der Karte; OFF = Standort am Handy ausgeschaltet. */
enum class LocationBanner { NONE, EXPLAIN, DENIED, OFF }

/** Wie „Folgen“ die Kamera auf Wanderansicht bringt (siehe [LocationState.followStart]). */
enum class FollowStart { ZOOM_NOW, ZOOM_WHILE_TRACKING, TRANSITION }

/** Standort-Hinweis in der Statuszeile; OFF = Standort am Handy ausgeschaltet (Suchen wäre vergeblich). */
enum class LocationStatus { NONE, SEARCHING, APPROXIMATE, OFF }

/** Was „Punkt hier“ auslöst. */
enum class PointHere { ASK_PERMISSION, SWITCHED_OFF, NEEDS_PRECISE, NO_FIX, TOO_INEXACT, SAVE }

/** Reine Regeln für Standort-Anzeige und Berechtigung, ohne Android — damit sie per Unit-Test prüfbar sind. */
object LocationState {
    /** Ab diesem Alter gilt eine genaue Position als veraltet: Pfeil grau, Hinweis „Suche GPS-Signal“. */
    const val STALE_AFTER_MS = 30_000L

    /** Android liefert ungefähre Positionen gedrosselt (etwa alle 10 min); vorher nicht grau zeigen. */
    const val STALE_AFTER_APPROXIMATE_MS = 15 * 60_000L

    /** Gröber ist eine Position oft Hunderte Meter daneben (Netz statt GPS); gilt für „Punkt hier“ und den Parkplatz. */
    const val MAX_POINT_ACCURACY_M = 50f

    /** So viel gröber als in der Meldung genannt darf die Position bei „Trotzdem speichern“ sein: Sie schwankt ständig. */
    private const val AGREED_FACTOR = 1.5f

    /** Gilt das „Trotzdem speichern“ zu einer Meldung mit [saidM] auch für eine Position mit [nowM]? null = nichts genannt. */
    fun stillAgreed(saidM: Float?, nowM: Float?): Boolean = saidM != null && nowM != null && nowM <= saidM * AGREED_FACTOR

    fun access(fine: Boolean, coarse: Boolean): LocationAccess = when {
        fine -> LocationAccess.PRECISE
        coarse -> LocationAccess.APPROXIMATE
        else -> LocationAccess.NONE
    }

    /**
     * Ein Punkt entsteht nur mit frischer, genauer Position: An einer alten Stelle wäre er falsch (Wald, Tunnel, GPS
     * aus), und der ungefähre Standort liegt bis zu Kilometer daneben (Review PR #33). Ist der Standort am Handy aus
     * ([locationOn] = false), hilft Warten nie; eine eben noch gemessene Position gilt trotzdem. Ist sie gröber als
     * [MAX_POINT_ACCURACY_M], entscheidet der Nutzer; [accuracyM] = null heißt: Genauigkeit unbekannt.
     */
    fun pointHere(access: LocationAccess, fix: FixState, locationOn: Boolean, accuracyM: Float? = null): PointHere {
        val precise = access == LocationAccess.PRECISE
        return when {
            access == LocationAccess.NONE -> PointHere.ASK_PERMISSION
            !locationOn && !(precise && fix == FixState.FRESH) -> PointHere.SWITCHED_OFF
            !precise -> PointHere.NEEDS_PRECISE
            fix != FixState.FRESH -> PointHere.NO_FIX
            accuracyM != null && accuracyM > MAX_POINT_ACCURACY_M -> PointHere.TOO_INEXACT
            else -> PointHere.SAVE
        }
    }

    fun staleAfterMs(access: LocationAccess): Long =
        if (access == LocationAccess.APPROXIMATE) STALE_AFTER_APPROXIMATE_MS else STALE_AFTER_MS

    /** Alter der Position aus `Location.elapsedRealtimeNanos` gegen die aktuelle Uhr (`SystemClock.elapsedRealtimeNanos`). */
    fun fix(fixElapsedNanos: Long?, nowElapsedNanos: Long, staleAfterMs: Long = STALE_AFTER_MS): FixState {
        if (fixElapsedNanos == null) return FixState.NONE
        val ageMs = (nowElapsedNanos - fixElapsedNanos) / 1_000_000
        return if (ageMs <= staleAfterMs) FixState.FRESH else FixState.STALE
    }

    /**
     * Noch nie gefragt → kurze Erklärung mit „Weiter“ (fragt im Zusammenhang statt beim Start).
     * Gefragt und nicht erlaubt → Hinweis mit Weg zu den Einstellungen, bis er geschlossen wird.
     * Erlaubt, aber am Handy ausgeschaltet ([locationOn] = false) → Hinweis mit Weg zum Schalter.
     */
    fun banner(access: LocationAccess, askedBefore: Boolean, dismissed: Boolean, locationOn: Boolean = true): LocationBanner = when {
        dismissed -> LocationBanner.NONE
        access != LocationAccess.NONE -> if (locationOn) LocationBanner.NONE else LocationBanner.OFF
        askedBefore -> LocationBanner.DENIED
        else -> LocationBanner.EXPLAIN
    }

    /** Ohne Karte oder ohne Erlaubnis kein Standort-Hinweis; „ungefähr“ geht vor „Suche“, weil dort nie GPS kommt. */
    fun status(access: LocationAccess, fix: FixState, hasMap: Boolean, locationOn: Boolean = true): LocationStatus = when {
        !hasMap || access == LocationAccess.NONE -> LocationStatus.NONE
        !locationOn -> LocationStatus.OFF
        access == LocationAccess.APPROXIMATE -> LocationStatus.APPROXIMATE
        fix != FixState.FRESH -> LocationStatus.SEARCHING
        else -> LocationStatus.NONE
    }

    /** Zoom beim Einschalten von „Folgen“: weit herausgezoomt → auf Wanderansicht, sonst Zoom behalten (null). */
    fun followZoom(currentZoom: Double): Double? = if (currentZoom < MIN_FOLLOW_ZOOM) FOLLOW_ZOOM else null

    /**
     * MapLibre zoomt beim Umschalten auf „Folgen“ nur über einen Kamera-Übergang zur bekannten Position. Ohne Position
     * (Kaltstart, frischer Prozess) verwirft es auch den Zoom im Folgen-Modus — dann Zoom sofort an der Kamera setzen.
     * Folgt die Karte schon, wird im Folgen-Modus gezoomt.
     */
    fun followStart(alreadyTracking: Boolean, hasFix: Boolean): FollowStart = when {
        !hasFix -> FollowStart.ZOOM_NOW
        alreadyTracking -> FollowStart.ZOOM_WHILE_TRACKING
        else -> FollowStart.TRANSITION
    }

    const val MIN_FOLLOW_ZOOM = 13.0
    const val FOLLOW_ZOOM = 15.0
}

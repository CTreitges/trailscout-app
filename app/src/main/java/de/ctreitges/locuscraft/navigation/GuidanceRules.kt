package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.routing.RoutingProfile

/**
 * Schwellen und Abstandsbänder der Führung je Fortbewegung. Startwerte aus der Planung (Fuß ≈ 40 m, Rad ≈ 60 m);
 * der Besitzer prüft sie beim Handtest HT7.
 *
 * @param offRouteM Abstand zur Linie, ab dem ein Fix als „daneben“ zählt
 * @param backOnRouteM Abstand, unter dem ein Fix wieder als „auf der Linie“ zählt (Hysterese: kleiner als [offRouteM])
 * @param fixesToLeave so viele Fixes in Folge über [offRouteM] melden die Abweichung
 * @param fixesToReturn so viele Fixes in Folge unter [backOnRouteM] heben sie wieder auf
 * @param maxAccuracyM Fixes mit schlechterer Genauigkeit zählen für die Abweichung nicht (kein Fehlalarm im Wald)
 * @param preAnnounceM Vorankündigung „In … Metern …“ sobald die Abbiegung höchstens so weit entfernt ist
 * @param nowM Ansage „Jetzt …“ sobald die Abbiegung höchstens so weit entfernt ist
 * @param chainM folgt die nächste Abbiegung in höchstens diesem Abstand, hängt die Jetzt-Ansage „…, dann …“ an
 * @param arrivalM Restdistanz, ab der das Ziel als erreicht gilt
 */
data class GuidanceRules(
    val offRouteM: Double,
    val backOnRouteM: Double,
    val fixesToLeave: Int,
    val fixesToReturn: Int,
    val maxAccuracyM: Double,
    val preAnnounceM: Double,
    val nowM: Double,
    val chainM: Double,
    val arrivalM: Double,
) {
    init {
        require(backOnRouteM < offRouteM) { "Hysterese: backOnRouteM < offRouteM" }
        require(nowM < preAnnounceM) { "Jetzt-Ansage liegt vor der Vorankündigung" }
        require(fixesToLeave >= 1 && fixesToReturn >= 1)
    }

    companion object {
        /** Zu Fuß (≈ 1,3 m/s): Vorankündigung ≈ 90 s, Jetzt-Ansage ≈ 15 s vor der Abbiegung. */
        val FOOT = GuidanceRules(
            offRouteM = 40.0,
            backOnRouteM = 25.0,
            fixesToLeave = 3,
            fixesToReturn = 2,
            maxAccuracyM = 40.0,
            preAnnounceM = 120.0,
            nowM = 20.0,
            chainM = 40.0,
            arrivalM = 20.0,
        )

        /** Mit dem Rad (≈ 5 m/s): Vorankündigung ≈ 50 s, Jetzt-Ansage ≈ 8 s vor der Abbiegung. */
        val BIKE = GuidanceRules(
            offRouteM = 60.0,
            backOnRouteM = 35.0,
            fixesToLeave = 3,
            fixesToReturn = 2,
            maxAccuracyM = 60.0,
            preAnnounceM = 250.0,
            nowM = 40.0,
            chainM = 80.0,
            arrivalM = 30.0,
        )

        fun forProfile(profile: RoutingProfile): GuidanceRules = when (profile) {
            RoutingProfile.HIKING -> FOOT
            RoutingProfile.BIKE -> BIKE
        }
    }
}

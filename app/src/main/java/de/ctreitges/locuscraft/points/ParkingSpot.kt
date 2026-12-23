package de.ctreitges.locuscraft.points

import android.content.Context
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.location.PointHere
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Wo das Auto steht: nur die Nummer eines normalen Punkts. Der Punkt selbst liegt in der Bibliothek und bleibt dort,
 * auch wenn der Parkplatz vergessen wird. Umgekehrt bleibt die Nummer, wenn der Punkt gelöscht wird: So ist er nach
 * „Rückgängig“ wieder der Parkplatz. Erst neu parken oder abholen ändert sie.
 */
class ParkingSpot(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val pointId: Long? get() = if (prefs.contains(KEY_POINT)) prefs.getLong(KEY_POINT, 0) else null

    /** [pointId] und jede Änderung daran, auch aus einer vorigen Activity, die gerade noch gespeichert hat. */
    val pointIds: Flow<Long?> = callbackFlow {
        val listener = OnSharedPreferenceChangeListener { _, _ -> trySend(pointId) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        send(pointId)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().distinctUntilChanged()

    fun remember(pointId: Long) = prefs.edit().putLong(KEY_POINT, pointId).apply()

    fun forget() = prefs.edit().remove(KEY_POINT).apply()

    private companion object {
        const val PREFS = "parking"
        const val KEY_POINT = "point"
    }
}

/** Warum ein Weg gerade nicht geht. */
enum class ParkingBlock { NOT_ALLOWED, APPROXIMATE, LOCATION_OFF, NO_FIX, TOO_INEXACT }

object ParkingRules {
    /** Dieselbe Prüfung wie beim Schnellpunkt; dazu eigene Gründe für ausgeschaltet und zu ungenau. null = es geht. */
    fun block(access: LocationAccess, locationOn: Boolean, fix: FixState, accuracyM: Float?): ParkingBlock? = when (LocationState.pointHere(access, fix, locationOn)) {
        PointHere.ASK_PERMISSION -> ParkingBlock.NOT_ALLOWED
        PointHere.NEEDS_PRECISE -> ParkingBlock.APPROXIMATE
        PointHere.SWITCHED_OFF -> ParkingBlock.LOCATION_OFF
        PointHere.NO_FIX -> if (locationOn) ParkingBlock.NO_FIX else ParkingBlock.LOCATION_OFF
        PointHere.TOO_INEXACT -> ParkingBlock.TOO_INEXACT
        PointHere.SAVE -> when {
            !locationOn -> ParkingBlock.LOCATION_OFF
            accuracyM != null && accuracyM > LocationState.MAX_POINT_ACCURACY_M -> ParkingBlock.TOO_INEXACT
            else -> null
        }
    }

    /**
     * Man steht am Auto: Es ist nicht weiter weg, als der Standort ungenau ist, eine Richtung wäre dann geraten. Mindestens eine Autolänge,
     * auch wenn die Genauigkeit fehlt. Ein ungenauer Standort behauptet es nur bis [AT_CAR_MAX_M], ein zu ungenauer nie.
     */
    fun atCar(distanceM: Double, accuracyM: Float?): Boolean {
        if (accuracyM != null && accuracyM > LocationState.MAX_POINT_ACCURACY_M) return false
        return distanceM <= (accuracyM?.toDouble() ?: AT_CAR_MIN_M).coerceIn(AT_CAR_MIN_M, AT_CAR_MAX_M)
    }

    private const val AT_CAR_MIN_M = 5.0
    private const val AT_CAR_MAX_M = 20.0
}

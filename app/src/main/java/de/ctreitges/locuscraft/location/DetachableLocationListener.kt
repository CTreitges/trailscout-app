package de.ctreitges.locuscraft.location

import android.location.Location
import android.location.LocationListener

/**
 * Standort-Zuhörer, der sein Ziel beim [detach] vergisst. LocationManager hält einen einmal angemeldeten Zuhörer über
 * Binder fest, auch nach `removeUpdates`, bis der Systemprozess ihn freigibt (Teil 5, Heap-Dump 08.12.: nach zehn
 * Kartenwechseln hingen zehn beendete MainActivity an `LocationManager$LocationListenerTransport.mListener` →
 * Zuhörer → Standort-Klasse des Kartenmotors → Activity). Ohne Ziel hält der Zuhörer nichts mehr fest.
 */
class DetachableLocationListener(target: (Location) -> Unit) : LocationListener {
    @Volatile
    private var target: ((Location) -> Unit)? = target

    override fun onLocationChanged(location: Location) {
        target?.invoke(location)
    }

    /** Beim Abbau der Kartenansicht, nach `removeUpdates`; danach kommt keine Position mehr an. */
    fun detach() {
        target = null
    }
}

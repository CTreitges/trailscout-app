package de.ctreitges.locuscraft

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * Hat das Gerät gerade Internet? Nur dann ist ein gescheiterter Abruf „kein Internet“; sonst liegt es am Server
 * (TS-INTERNET). Wird bei jedem Fehler frisch gelesen, es gibt keinen gemerkten Stand.
 *
 * Context7: Android Developers — `ConnectivityManager.getActiveNetwork()` und `getNetworkCapabilities(Network)`
 * (brauchen `ACCESS_NETWORK_STATE`, liefern `null` ohne Netz); `NET_CAPABILITY_INTERNET` heißt nur „soll ins Internet“,
 * `NET_CAPABILITY_VALIDATED` „System hat echte Verbindung festgestellt“ (fehlt z. B. im WLAN mit Anmeldeseite) —
 * „apps interested in actual connectivity should usually look at both“.
 *
 * Grenzen: Nach einem Datenabriss oder bei einem VPN ohne Validierungspflicht kann `VALIDATED` kurz noch stehen; dann
 * heißt es „antwortet nicht“ statt „kein Internet“ (die harmlose Richtung, Prüfrunde 1 PR #47).
 */
object NetworkState {
    fun isOnline(context: Context): Boolean = try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } catch (e: RuntimeException) { // z. B. SecurityException aus dem Systemdienst: Meldung statt Absturz (R17)
        false
    }
}

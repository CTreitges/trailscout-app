package de.ctreitges.locuscraft.area.files

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import de.ctreitges.locuscraft.NetworkState
import de.ctreitges.locuscraft.area.AreaNetwork
import de.ctreitges.locuscraft.area.NetworkKind
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Beobachtet das Standard-Netz des Handys für die Schlange [de.ctreitges.locuscraft.area.AreaDownloads]. „WLAN“ heißt
 * hier: ein Netz ohne Kosten; ein WLAN vom Handy eines anderen (Hotspot) zählt wie mobiles Netz.
 *
 * Quelle: Android Developers, `ConnectivityManager.registerDefaultNetworkCallback` (meldet das aktuelle Netz gleich nach
 * dem Anmelden, `onLost` nur ohne Nachfolger) und `NetworkCapabilities.NET_CAPABILITY_NOT_METERED`. Den Stand liefert im
 * Rückruf nur der Parameter; `getNetworkCapabilities` kann dort noch den alten melden.
 *
 * Sperrt Android der App das Netz (Bildschirm aus oder andere App vorn, Doze, Datensparen), bleibt das Netz selbst bestehen:
 * `getActiveNetwork` liefert null („if the default network is blocked for the caller“), der Rückruf nennt weiter seine
 * Eigenschaften und meldet die Sperre nur mit `onBlockedStatusChanged`. Nach `onAvailable` kommen „always immediately“ erst
 * die Eigenschaften, zuletzt die Sperre. Quelle: AOSP `ConnectivityManager.java`, Beschreibungen dieser Methoden.
 */
class NetworkWatch(context: Context) : AreaNetwork {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(ConnectivityManager::class.java)

    override fun now(): NetworkKind = try {
        kind(manager?.getNetworkCapabilities(manager.activeNetwork))
    } catch (_: RuntimeException) { // aus dem Systemdienst, wie in NetworkState
        NetworkKind.NONE
    }

    override fun online(): Boolean = NetworkState.isOnline(context)

    override val changes: Flow<NetworkKind> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var unblockedKind = NetworkKind.NONE

            /** null = für dieses Netz noch nicht gesagt; bis dahin gilt der letzte Stand. */
            private var blocked: Boolean? = null

            override fun onAvailable(network: Network) {
                blocked = null
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                unblockedKind = kind(capabilities)
                report()
            }

            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                this.blocked = blocked
                report()
            }

            private fun report() {
                blocked?.let { trySend(if (it) NetworkKind.NONE else unblockedKind) }
            }

            override fun onLost(network: Network) {
                trySend(NetworkKind.NONE)
            }
        }
        trySend(now()) // ohne Netz meldet sich der Rückruf beim Anmelden nicht
        val registered = try {
            manager?.registerDefaultNetworkCallback(callback)
            manager != null
        } catch (_: RuntimeException) { // zu viele Anmeldungen beim Systemdienst
            false
        }
        while (!registered) { // ohne Rückruf nachsehen, sonst lüde die Schlange nach dem WLAN unbemerkt mobil weiter
            delay(LOOK_AGAIN_MS)
            trySend(now())
        }
        awaitClose { manager?.unregisterNetworkCallback(callback) }
    }.conflate().distinctUntilChanged()

    private fun kind(capabilities: NetworkCapabilities?): NetworkKind = when {
        capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true -> NetworkKind.NONE
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> NetworkKind.UNMETERED
        else -> NetworkKind.METERED
    }

    private companion object {
        const val LOOK_AGAIN_MS = 5_000L
    }
}

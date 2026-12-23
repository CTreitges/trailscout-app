package de.ctreitges.locuscraft.area.files

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET
import android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED
import android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.area.NetworkKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowConnectivityManager
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.util.concurrent.TimeUnit

/** WLAN, mobil oder kein Netz: was die Schlange vom Handy erfährt, auch wenn es sich beim Laden ändert. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NetworkWatchTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val watch = NetworkWatch(context)

    private val wifi = network(NET_CAPABILITY_INTERNET, NET_CAPABILITY_VALIDATED, NET_CAPABILITY_NOT_METERED)
    private val mobile = network(NET_CAPABILITY_INTERNET, NET_CAPABILITY_VALIDATED)

    // Context7: Robolectric ShadowConnectivityManager.setNetworkCapabilities, ShadowNetworkCapabilities.addCapability
    private fun network(vararg capabilities: Int): NetworkCapabilities =
        ShadowNetworkCapabilities.newInstance().also { caps -> capabilities.forEach { shadowOf(caps).addCapability(it) } }

    private fun use(capabilities: NetworkCapabilities) = shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, capabilities)

    @Test
    fun onlyANetworkWithoutCostsCountsAsWifi() {
        use(wifi)
        assertEquals(NetworkKind.UNMETERED, watch.now())
        use(mobile)
        assertEquals(NetworkKind.METERED, watch.now())
        use(network(NET_CAPABILITY_NOT_METERED)) // z. B. WLAN eines Druckers ohne Internet
        assertEquals(NetworkKind.NONE, watch.now())
        shadowOf(manager).setDefaultNetworkActive(false) // Flugmodus
        assertEquals(NetworkKind.NONE, watch.now())
    }

    @Test
    fun aWifiWithALoginPageIsWifiButNotOnline() {
        use(network(NET_CAPABILITY_INTERNET, NET_CAPABILITY_NOT_METERED))
        assertEquals(NetworkKind.UNMETERED, watch.now())
        assertFalse(watch.online())
        use(wifi)
        assertTrue(watch.online())
    }

    @Test
    fun everyChangeArrivesOnceUntilTheQueueStopsListening() {
        use(wifi)
        val seen = mutableListOf<NetworkKind>()
        val listening = CoroutineScope(Dispatchers.Unconfined).launch { watch.changes.collect { seen += it } }
        assertEquals("gleich der Stand von jetzt", listOf(NetworkKind.UNMETERED), seen)

        val callback = shadowOf(manager).networkCallbacks.single()
        val network = manager.activeNetwork!!
        callback.tell(network, wifi) // so meldet sich Android gleich nach dem Anmelden
        callback.onCapabilitiesChanged(network, mobile)
        callback.onCapabilitiesChanged(network, mobile) // z. B. nur die Signalstärke
        callback.onLost(network)
        callback.onCapabilitiesChanged(network, wifi)
        assertEquals(listOf(NetworkKind.UNMETERED, NetworkKind.METERED, NetworkKind.NONE, NetworkKind.UNMETERED), seen)

        listening.cancel()
        assertEquals("abgemeldet", 0, shadowOf(manager).networkCallbacks.size)
    }

    /** Ein neues Netz: Android nennt in dieser Folge das Netz, seine Eigenschaften und ob es für die App gesperrt ist. */
    private fun ConnectivityManager.NetworkCallback.tell(network: Network, capabilities: NetworkCapabilities, blocked: Boolean = false) {
        onAvailable(network)
        onCapabilitiesChanged(network, capabilities)
        onBlockedStatusChanged(network, blocked)
    }

    /** Bildschirm aus: Das WLAN bleibt gemeldet, aber die App kommt nicht ins Netz. */
    @Test
    fun aBlockedNetworkIsNoNetworkUntilTheBlockEnds() {
        use(wifi)
        val network = manager.activeNetwork!!
        shadowOf(manager).setDefaultNetworkActive(false) // gesperrt: activeNetwork ist null
        val seen = mutableListOf<NetworkKind>()
        val listening = CoroutineScope(Dispatchers.Unconfined).launch { watch.changes.collect { seen += it } }
        val callback = shadowOf(manager).networkCallbacks.single()
        callback.tell(network, wifi, blocked = true)
        assertEquals("angemeldet bei gesperrtem WLAN", listOf(NetworkKind.NONE), seen)
        callback.onBlockedStatusChanged(network, false)
        assertEquals("Ende der Sperre", NetworkKind.UNMETERED, seen.last())
        callback.onBlockedStatusChanged(network, true)
        callback.onCapabilitiesChanged(network, wifi) // z. B. die Signalstärke
        callback.tell(network, mobile, blocked = true) // Wechsel zum mobilen Netz, weiter gesperrt
        assertEquals(listOf(NetworkKind.NONE, NetworkKind.UNMETERED, NetworkKind.NONE), seen)
        callback.onBlockedStatusChanged(network, false)
        assertEquals("jetzt das neue Netz", NetworkKind.METERED, seen.last())
        listening.cancel()
    }

    /** Lehnt Android die Anmeldung ab, fragt die Schlange nach. Sonst lüde sie nach dem WLAN unbemerkt mobil weiter. */
    @Test
    @Config(shadows = [FullConnectivityManager::class])
    fun withoutACallbackItLooksAgain() {
        use(wifi)
        val seen = mutableListOf<NetworkKind>()
        val listening = CoroutineScope(Dispatchers.Main.immediate).launch { watch.changes.collect { seen += it } }
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(1, TimeUnit.MINUTES)
        assertEquals(listOf(NetworkKind.UNMETERED), seen)
        use(mobile)
        looper.idleFor(6, TimeUnit.SECONDS)
        assertEquals(listOf(NetworkKind.UNMETERED, NetworkKind.METERED), seen)
        listening.cancel()
    }

    /** Android erlaubt nur eine begrenzte Zahl von Anmeldungen je App. */
    @Implements(ConnectivityManager::class)
    class FullConnectivityManager : ShadowConnectivityManager() {
        @Implementation
        override fun registerDefaultNetworkCallback(networkCallback: ConnectivityManager.NetworkCallback): Unit = throw IllegalStateException("TooManyRequests")
    }
}

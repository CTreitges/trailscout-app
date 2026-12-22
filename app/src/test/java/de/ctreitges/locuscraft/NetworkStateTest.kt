package de.ctreitges.locuscraft

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * Netzstatus für die Meldung „kein Internet“ (TS-INTERNET): nur geprüftes Internet zählt.
 * Context7: Robolectric ShadowConnectivityManager (setNetworkCapabilities, setDefaultNetworkActive),
 * ShadowNetworkCapabilities (newInstance, addCapability).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NetworkStateTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    private fun network(vararg capabilities: Int) = shadowOf(cm).setNetworkCapabilities(
        cm.activeNetwork,
        ShadowNetworkCapabilities.newInstance().also { caps -> capabilities.forEach { shadowOf(caps).addCapability(it) } },
    )

    @Test
    fun validatedInternetIsOnline() {
        network(NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        assertTrue(NetworkState.isOnline(context))
    }

    @Test
    fun internetWithoutValidationIsOffline() { // z. B. WLAN mit Anmeldeseite (captive portal)
        network(NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        assertFalse(NetworkState.isOnline(context))
    }

    @Test
    fun failingSystemServiceIsOfflineNotACrash() { // Prüfrunde 1, Fund 5 (R17): Ausnahme aus dem System → kein Absturz
        val broken = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? = throw SecurityException("Package android does not belong to …")
        }
        assertFalse(NetworkState.isOnline(broken))
    }

    @Test
    fun noActiveNetworkIsOffline() { // Flugmodus, WLAN und mobile Daten aus
        network(NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowOf(cm).setDefaultNetworkActive(false)
        assertFalse(NetworkState.isOnline(context))
    }
}

package de.ctreitges.locuscraft.ui.theme

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

/**
 * Randlos mit hellen Symbolen in Status- und Navigationsleiste, unabhängig vom Hell/Dunkel-Modus des Systems
 * (die App ist fest dunkel). Context7: Compose „Set up edge-to-edge“ — enableEdgeToEdge mit SystemBarStyle.dark.
 */
fun ComponentActivity.enableDarkEdgeToEdge() {
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
    )
}

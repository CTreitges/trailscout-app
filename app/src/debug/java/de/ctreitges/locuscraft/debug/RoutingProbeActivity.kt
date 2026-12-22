package de.ctreitges.locuscraft.debug

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import de.ctreitges.locuscraft.routing.BRouterEngine
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.files.RoutingFiles
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Nur Debug-Build (Build-Spike M2a, Abnahme A3): rechnet die Probe-Routen mit der eingebetteten Engine aus den Kacheln
 * im App-Speicher und misst die Rechenzeit. Start nur per adb-Shell (Manifest: Berechtigung DUMP):
 * `adb shell am start -n de.ctreitges.locuscraft/.debug.RoutingProbeActivity`, Ergebnis in Logcat (Tag LcRoutingProbe)
 * und auf dem Bildschirm.
 */
class RoutingProbeActivity : ComponentActivity() {
    private val probes = listOf(
        Probe("Nürburg → Hohe Acht", RoutingProfile.HIKING, GeoPoint(50.3434, 6.9524), GeoPoint(50.3864, 7.0115)),
        Probe("Adenau → Daun", RoutingProfile.BIKE, GeoPoint(50.3838, 6.9339), GeoPoint(50.1975, 6.8306)),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = TextView(this).apply { textSize = 20f; setPadding(48, 160, 48, 48); text = "Rechne …" }
        setContentView(view)
        lifecycleScope.launch {
            val lines = withContext(Dispatchers.Default) { runProbes() }
            view.text = lines.joinToString("\n\n")
        }
    }

    private fun runProbes(): List<String> {
        val engine = RoutingFiles.engine(this).also { current = it }
        val lines = mutableListOf<String>()
        for (probe in probes) {
            for (run in listOf("kalt", "warm")) {
                if (isDestroyed) return lines
                val start = SystemClock.elapsedRealtime()
                val result = engine.route(listOf(probe.from, probe.to), probe.profile)
                val ms = SystemClock.elapsedRealtime() - start
                val line = when (result) {
                    is RouteResult.Success -> with(result.route) {
                        "${probe.name} (${probe.profile}, $run): $ms ms, $lengthM m, ${hints.size} Hinweise, " +
                            "Anstieg $ascentM m, Dauer ${durationS / 60} min"
                    }
                    else -> "${probe.name} (${probe.profile}, $run): $ms ms, Fehler $result"
                }
                Log.i(TAG, line)
                lines += line
            }
        }
        return lines
    }

    /** Läuft noch eine Berechnung, wenn die Activity endet (z. B. Drehen), wird sie gestoppt (Review PR #13). */
    @Volatile
    private var current: BRouterEngine? = null

    override fun onDestroy() {
        current?.cancel()
        super.onDestroy()
    }

    private data class Probe(val name: String, val profile: RoutingProfile, val from: GeoPoint, val to: GeoPoint)

    private companion object {
        const val TAG = "LcRoutingProbe"
    }
}

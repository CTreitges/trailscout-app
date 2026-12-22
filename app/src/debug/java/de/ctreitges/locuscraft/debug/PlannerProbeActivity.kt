package de.ctreitges.locuscraft.debug

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import de.ctreitges.locuscraft.AppIntents
import de.ctreitges.locuscraft.routing.RoutingProfile

/**
 * Nur Debug-Build (Mengentest M2a Teil 3): öffnet den Routenplaner mit vorgegebenen Punkten, damit eine Route mit
 * vielen Zwischenpunkten nicht per Fingertipp gesetzt werden muss. Start nur per adb-Shell (Manifest: Berechtigung DUMP):
 * `adb shell am start -n de.ctreitges.locuscraft/.debug.PlannerProbeActivity --es points "50.38,6.93;50.20,6.83" --es profile BIKE`.
 * Rechenzeit steht danach in Logcat (Tag LcPlanner).
 */
class PlannerProbeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val coords = parse(intent.getStringExtra("points").orEmpty())
        val profile = RoutingProfile.entries.firstOrNull { it.name == intent.getStringExtra("profile") } ?: RoutingProfile.HIKING
        if (coords == null || coords.size < 4) {
            Log.w(TAG, "points fehlt oder ungültig: „lat,lon;lat,lon;…“ mit mindestens zwei Punkten")
        } else {
            startActivity(AppIntents.planIntent(this, coords, profile))
        }
        finish()
    }

    /** „lat,lon;lat,lon“ → lat, lon im Wechsel; null bei ungültiger Zahl. */
    private fun parse(text: String): DoubleArray? = text.split(';').filter { it.isNotBlank() }.flatMap { pair ->
        pair.split(',').map { it.trim().toDoubleOrNull() ?: return null }.takeIf { it.size == 2 } ?: return null
    }.toDoubleArray()

    private companion object {
        const val TAG = "LcPlannerProbe"
    }
}

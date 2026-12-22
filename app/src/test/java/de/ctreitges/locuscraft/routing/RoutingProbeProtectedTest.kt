package de.ctreitges.locuscraft.routing

import android.content.ComponentName
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Die Debug-Routing-Probe (A3) ist exportiert, aber nur mit DUMP startbar — die hat die adb-Shell, keine App. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RoutingProbeProtectedTest {
    @Test
    fun probeNeedsDumpPermission() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getActivityInfo(
            ComponentName(context, "de.ctreitges.locuscraft.debug.RoutingProbeActivity"), 0,
        )
        assertEquals("android.permission.DUMP", info.permission)
    }

    /** Planer-Probe (Mengentest M2a Teil 3) gleich geschützt: keine fremde App kann den Planer mit Punkten füttern. */
    @Test
    fun plannerProbeNeedsDumpPermission() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getActivityInfo(
            ComponentName(context, "de.ctreitges.locuscraft.debug.PlannerProbeActivity"), 0,
        )
        assertEquals("android.permission.DUMP", info.permission)
    }

    /** Mapsforge-Probe (Spike S1) gleich geschützt: keine fremde App kann sie mit einem Dateinamen starten. */
    @Test
    fun mapsforgeProbeNeedsDumpPermission() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getActivityInfo(
            ComponentName(context, "de.ctreitges.locuscraft.debug.MapsforgeProbeActivity"), 0,
        )
        assertEquals("android.permission.DUMP", info.permission)
    }
}

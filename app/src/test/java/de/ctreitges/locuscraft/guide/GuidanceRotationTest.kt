package de.ctreitges.locuscraft.guide

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.map.MapEngine
import de.ctreitges.locuscraft.navigation.GuidanceRules
import de.ctreitges.locuscraft.navigation.GuidanceTarget
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/** Prüfbericht TF-FIRSTRUN: Drehen während einer Erlaubnis-Frage vor der Navigation verlor das Ziel. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class GuidanceRotationTest {
    private val target = GuidanceTarget.FollowTrack("Runde", listOf(GeoPoint(50.3434, 6.9524), GeoPoint(50.3450, 6.9524)), GuidanceRules.FOOT)
    private var asked = 0
    private var started = 0
    private var message: String? = null

    @After
    fun clean() {
        NavigationHub.pending = null
    }

    /** Attrappe für Schnittstellen, deren Antworten hier egal sind. */
    private inline fun <reified T> stub(): T = stub(T::class.java) as T

    private fun stub(type: Class<*>): Any = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
        val result = method.returnType
        when {
            result == Boolean::class.javaPrimitiveType -> false
            result.isInterface && result.name.startsWith("de.ctreitges") -> stub(result)
            else -> null
        }
    }

    private fun starter(activity: ComponentActivity) = GuidanceStarter(
        activity, LocationController(activity, stub<MapEngine>(), null) { null }, { emptyList() },
        onMessage = { message = it }, askPermissions = { asked++ }, onStarted = { started++ },
    )

    private fun allowLocation(activity: ComponentActivity) =
        shadowOf(activity.application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun launch(): ActivityController<ComponentActivity> = Robolectric.buildActivity(ComponentActivity::class.java).setup()

    @Test
    fun navigationStartsAfterRotatingDuringTheQuestion() {
        val controller = launch()
        starter(controller.get()).start(target)
        assertEquals(1, asked)
        controller.recreate()
        allowLocation(controller.get())
        val turned = starter(controller.get())
        assertTrue("nach dem Ja geht es los", turned.onPermission())
        assertSame(target, NavigationHub.pending)
        assertEquals(1, started)
        assertNull("kein „Bitte noch einmal tippen“", message)
        assertFalse("nur einmal", turned.onPermission())
    }

    /** Wird die App ganz beendet, ist das Ziel weg: Dann sagt sie es, statt still nichts zu tun. */
    @Test
    fun aNewStartOfTheAppAsksToTapAgain() {
        val first = launch()
        starter(first.get()).start(target)
        first.pause().stop().destroy()
        val fresh = launch().get()
        allowLocation(fresh)
        assertFalse(starter(fresh).onPermission())
        assertNull(NavigationHub.pending)
        assertEquals(fresh.getString(R.string.nav_tap_again), message)
    }
}

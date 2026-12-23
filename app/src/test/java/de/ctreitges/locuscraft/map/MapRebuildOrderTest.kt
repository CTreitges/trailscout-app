package de.ctreitges.locuscraft.map

import android.Manifest
import android.app.Application
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.location.MapLocation
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.lang.reflect.Proxy

/**
 * TF-BLANKMAP: Beim Neuaufbau setzt die App erst die gemerkte Lage, dann folgt sie. Das hält nur, wenn der Kartenmotor
 * den Standort erst nach `onMapLoaded` bereit meldet. MapLibre läuft im Unit-Test nicht (native Bibliothek), darum
 * zwei Teile: die Reihenfolge in `showMap` beider Motoren am Quelltext, ihre Folge mit einem nachgestellten Motor.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MapRebuildOrderTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val calls = mutableListOf<String>()
    private var attached = false
    private var load: () -> Unit = {}

    private inline fun <reified T> fake(crossinline answer: (String, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            answer(method.name, args ?: emptyArray()) ?: if (method.returnType == Boolean::class.javaPrimitiveType) false else null
        } as T

    @Test
    fun theSavedViewComesBeforeFollowing() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val mapLocation = fake<MapLocation> { name, _ ->
            when (name) {
                "isAttached" -> attached
                "follow" -> { calls += "follow"; null }
                else -> null
            }
        }
        @Suppress("UNCHECKED_CAST")
        val engine = fake<MapEngine> { name, args ->
            when (name) {
                "getView" -> View(app)
                "getLocation" -> mapLocation
                "getKind" -> MapKind.PMTILES
                "setPosition" -> { calls += "setPosition"; null }
                "showMap" -> {
                    load = { (args[1] as () -> Unit)(); attached = true; (args[2] as () -> Unit)() }
                    null
                }
                else -> null
            }
        }
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()
        val saved = Bundle().apply { putBoolean(LocationController.KEY_FOLLOWING, true) }
        val location = LocationController(activity, engine, saved) { null }
        MapCamera(activity, engine, location)
            .showMap(MapSource.Pmtiles(File("eifel.pmtiles"), null), moveCamera = false, restore = MapPosition(GeoPoint(50.3, 6.9), 17.0))
        location.setStarted(true)
        location.refreshAccess() // onResume, bevor die Karte geladen ist
        assertEquals("vor dem Laden", emptyList<String>(), calls)
        load()
        assertEquals(listOf("setPosition", "follow"), calls)
    }

    /** Die Activity läuft im Unit-Test nicht (MapLibre). Fehlt einer der beiden Aufrufe, geht die Karte nach dem Drehen auf 0°/0° auf. */
    @Test
    fun theActivityLetsTheCameraSaveAndRestoreTheView() {
        val source = File("src/main/java/de/ctreitges/locuscraft/MainActivity.kt").readText()
        fun body(name: String) = source.substringAfter("override fun $name(").substringBefore("\n    }\n").lines()
            .map { it.substringBefore("//").trim() }
        assertTrue("onCreate öffnet die Karte nicht mit dem Bundle", body("onCreate").any { "camera.open(it, savedInstanceState)" in it })
        val save = body("onSaveInstanceState").singleOrNull { it.startsWith("camera.saveState(outState") }
        assertTrue("onSaveInstanceState sichert die Lage nicht", save != null)
        assertTrue("Stelle des Fadenkreuzes fehlt: $save", "mapPoint.spotNow()" in save!!)
    }

    /** Sonst zöge die erste Erlaubnis für den Standort die Karte unter dem Kreuz weg (Wirkung: MapRebuildTest). */
    @Test
    fun theActivityTellsTheLocationWhetherTheCrossStands() {
        val source = File("src/main/java/de/ctreitges/locuscraft/MainActivity.kt").readText()
        val created = source.lines().single { "location = LocationController(" in it }
        assertTrue("Fadenkreuz fehlt: $created", "crossStands = { mapPoint.active }" in created)
    }

    @Test
    fun bothEnginesOfferTheLocationOnlyAfterTheView() {
        for (engine in listOf("maplibre/MapLibreEngine.kt", "mapsforge/MapsforgeEngine.kt")) {
            val source = File("src/main/java/de/ctreitges/locuscraft/map/$engine").readText()
            val showMap = source.substringAfter("override fun showMap(").substringBefore("\n    }\n")
            val order = listOf("onMapLoaded()", "location.attach(", "onReady()").map { showMap.indexOf(it) }
            assertTrue("$engine: Lage, Standort, bereit stehen bei $order", order.all { it >= 0 } && order == order.sorted())
        }
    }
}

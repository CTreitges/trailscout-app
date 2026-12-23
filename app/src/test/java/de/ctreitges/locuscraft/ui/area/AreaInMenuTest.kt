package de.ctreitges.locuscraft.ui.area

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.MainActivity
import de.ctreitges.locuscraft.MainMenus
import de.ctreitges.locuscraft.OpenMenu
import de.ctreitges.locuscraft.areaActions
import de.ctreitges.locuscraft.elevation.files.ElevationData
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.location.MapLocation
import de.ctreitges.locuscraft.map.MapCamera
import de.ctreitges.locuscraft.map.MapEngine
import de.ctreitges.locuscraft.map.MapFiles
import de.ctreitges.locuscraft.map.MapImporter
import de.ctreitges.locuscraft.map.MapManager
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.map.MapsforgeFixture
import de.ctreitges.locuscraft.map.PmtilesFixture
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.ui.LibraryController
import de.ctreitges.locuscraft.ui.NoticeConditions
import de.ctreitges.locuscraft.ui.Screen
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.ui.settings.SettingsPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.lang.reflect.Proxy

/**
 * „Daten für diese Gegend“ so, wie es in [MainActivity] steckt: echte Dateien, echte Schlange, echte Wege. Nur `onCreate`
 * läuft nicht (Kartenmotor), darum bekommt die Activity ihre Teile hier; der Motor ist nachgestellt.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AreaInMenuTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private var visible: GeoBox? = null
    private var open by mutableStateOf<OpenMenu?>(OpenMenu.AREA)
    private var closed = 0

    private inline fun <reified T> fake(crossinline answer: (String, Array<Any?>?) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            answer(method.name, args) ?: if (method.returnType == Boolean::class.javaPrimitiveType) false else null
        } as T

    private val mapLocation = fake<MapLocation> { _, _ -> null }

    /** Zeigt jede Karte sofort. */
    private val engine = fake<MapEngine> { name, args ->
        when (name) {
            "getView" -> View(app)
            "getLocation" -> mapLocation
            "visibleBox" -> visible
            "showMap" -> args!!.drop(1).forEach { @Suppress("UNCHECKED_CAST") (it as () -> Unit)() }.let { null }
            else -> null
        }
    }

    private val activity: MainActivity = Robolectric.buildActivity(MainActivity::class.java).get().apply {
        val screen = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        library = LibraryController(app, TestScope(), MemoryLibraryDao()) {}
        maps = MapManager(app, scope, onShowMap = {}) {}
        routing = RoutingData(app, scope)
        elevation = ElevationData(app, scope)
        mapEngine = engine
        location = LocationController(screen, engine, null) { null }
        camera = MapCamera(screen, engine, location)
    }

    private fun showMenu() = rule.show(1f) {
        activity.MainMenus(open, onOpen = { open = it }, navigating = false, recording = null, requestLocation = {})
    }

    private fun awaitText(text: String) {
        rule.waitUntil(20_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(text).assertIsDisplayed()
    }

    private fun tap(text: String) {
        rule.onNodeWithText(text).performClick()
        rule.waitForIdle()
    }

    private fun addMap(name: String) = File(MapImporter.mapsDir(app), name).writeBytes(PmtilesFixture.file(bodyBytes = 100))

    @Test
    fun withoutAMapThePathLeadsFromTheChoiceToMapsAndData() {
        showMenu()
        awaitText("Wo in Deutschland willst du wandern?")
        tap("In der Mitte")
        awaitText("Du brauchst den Teil Mitte (Germany-Mid).")
        tap("Karte holen")
        assertNull("das Blatt ist zu", open)
        assertEquals(Screen.SETTINGS to SettingsPage.MAPS, activity.library.screen to activity.settingsPage)
    }

    @Test
    fun withAMapTheSheetShowsWhatTheMapShows() {
        visible = GeoBox(47.9, 10.9, 48.1, 11.1)
        activity.camera.showMap(MapSource.OpenAndroMaps(emptyList(), theme = null), moveCamera = false)
        showMenu()
        awaitText("Du brauchst den Teil Süd (Germany-South).")
        tap("Schließen")
        assertNull(open)
    }

    @Test
    fun showThisMapChoosesExactlyThatMap() {
        addMap("eifel.pmtiles")
        addMap("harz.pmtiles")
        File(MapImporter.dirs(app).oam.apply { mkdirs() }, "Germany-Mid.map").writeBytes(MapsforgeFixture.file())
        activity.maps.load()
        val actions = activity.areaActions { closed++ }
        for (choice in listOf("harz.pmtiles", MapFiles.OAM_CHOICE, "eifel.pmtiles")) {
            actions.onShowMap(choice)
            val active = activity.maps.active
            assertEquals(choice, if (active is MapSource.OpenAndroMaps) MapFiles.OAM_CHOICE else active?.name)
        }
        actions.onShowMap("gelöscht.pmtiles")
        assertEquals("eine Karte, die es nicht mehr gibt, ändert nichts", "eifel.pmtiles", activity.maps.active?.name)
        assertEquals("das Blatt bleibt und zeigt den neuen Stand", 0, closed)
    }

    @Test
    fun withoutABrowserTheSheetMakesRoomForTheMessage() {
        shadowOf(app).checkActivities(true)
        var said: String? = null
        rule.setContent { said = activity.messages.shown(NoticeConditions())?.message?.text }
        activity.areaActions { closed++ }.onBrowser()
        rule.waitForIdle()
        assertEquals(1, closed)
        assertEquals("Kein Browser gefunden. Die Seite ist openandromaps.org.", said)

        val browser = ComponentName("org.browser", "org.browser.Start")
        shadowOf(app.packageManager).addOrUpdateActivity(
            ActivityInfo().apply {
                packageName = browser.packageName
                name = browser.className
            },
        )
        shadowOf(app.packageManager).addIntentFilterForActivity(
            browser,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("https")
            },
        )
        activity.areaActions { closed++ }.onBrowser()
        assertEquals("mit Browser bleibt das Blatt offen", 1, closed)
        assertEquals(MapSource.OAM_PAGE, shadowOf(activity).nextStartedActivity.dataString)
    }
}

package de.ctreitges.locuscraft.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.FindOverlay
import de.ctreitges.locuscraft.MainActivity
import de.ctreitges.locuscraft.MainMenus
import de.ctreitges.locuscraft.OpenMenu
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.location.MapLocation
import de.ctreitges.locuscraft.map.MapEngine
import de.ctreitges.locuscraft.map.MapImport
import de.ctreitges.locuscraft.map.MapImportError
import de.ctreitges.locuscraft.map.MapManager
import de.ctreitges.locuscraft.offline.NearbyKind
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.ui.settings.SettingsPage
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * „Karte hinzufügen“ im Blatt „Karte wählen“ (TF-ADDMAP) mit den echten Teilen von [MainActivity]: Menü, Dateiauswahl
 * und Weg danach. Nur `onCreate` läuft nicht (Kartenmotor), darum bekommt die Activity ihre Teile hier.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AddMapTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = Uri.parse("content://downloads/Eifel.zip")
    private val imported = mutableListOf<Uri>()
    private val result = CompletableDeferred<MapImport>()

    /** Der Stand einer Übernahme gilt für die ganze App: beenden, sonst sieht ihn der nächste Test. */
    @After
    fun finishImport() {
        rule.runOnUiThread { result.complete(MapImport.Failed(MapImportError.CANCELLED)) }
    }

    private fun activity(): MainActivity = Robolectric.buildActivity(MainActivity::class.java).get().apply {
        library = LibraryController(context, TestScope(), MemoryLibraryDao()) {}
        maps = MapManager(
            context, CoroutineScope(Dispatchers.Unconfined), onShowMap = {},
            importer = { uri, _, _ -> imported += uri; result.await() },
        ) {}
    }

    /** Sichtbar wie nach `onStart`: Erst dann kommt das Ergebnis der Dateiauswahl an. */
    private fun MainActivity.visible() {
        // Den gemerkten Zustand liest sonst onCreate ein; ohne ihn lässt die Activity sich nicht starten.
        val field = ComponentActivity::class.java.getDeclaredField("savedStateRegistryController").apply { isAccessible = true }
        (field.get(this) as SavedStateRegistryController).performRestore(null)
        (lifecycle as LifecycleRegistry).currentState = Lifecycle.State.STARTED
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tapAddMap(activity: MainActivity) {
        rule.show(1f) { activity.MainMenus(OpenMenu.MAPS, onOpen = {}, navigating = false, recording = null, requestLocation = {}) }
        rule.onNodeWithText("Karte hinzufügen", substring = true).performClick()
        rule.waitForIdle()
    }

    /** Nummer der offenen Dateiauswahl; rot, wenn keine offen ist. */
    private fun requestOf(activity: MainActivity): Int {
        val started = shadowOf(activity).nextStartedActivityForResult ?: error("Keine Dateiauswahl offen, Bildschirm: ${activity.library.screen}")
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, started.intent.action)
        return started.requestCode
    }

    private fun MainActivity.answer(request: Int, uri: Uri?) = rule.runOnUiThread {
        activityResultRegistry.dispatchResult(
            request, if (uri == null) Activity.RESULT_CANCELED else Activity.RESULT_OK, uri?.let { Intent().setData(it) },
        )
    }

    @Test
    fun addMapInTheSheetOpensTheFilePickerNotTheSettings() {
        val activity = activity()
        tapAddMap(activity)
        requestOf(activity)
        assertEquals(Screen.MAP, activity.library.screen)
        rule.onNodeWithText("Karte hinzufügen").assertIsDisplayed() // ohne „…“, wie der Knopf in den Einstellungen
    }

    @Test
    fun pickedFileIsImportedAndMapsAndDataOpens() {
        val activity = activity()
        activity.visible()
        tapAddMap(activity)
        activity.answer(requestOf(activity), file)
        assertEquals(listOf(file), imported)
        assertEquals("Der Fortschritt steht schon da", true, activity.maps.importing)
        assertEquals(Screen.SETTINGS to SettingsPage.MAPS, activity.library.screen to activity.settingsPage)
    }

    @Test
    fun cancelledPickerStaysOnTheMap() {
        val activity = activity()
        activity.visible()
        tapAddMap(activity)
        activity.answer(requestOf(activity), null)
        assertEquals(emptyList<Uri>(), imported)
        assertEquals(Screen.MAP, activity.library.screen)
        assertNull(activity.settingsPage)
    }

    /** Drehen bei offener Dateiauswahl: Die neue Activity bekommt das Ergebnis der alten. */
    @Test
    fun pickedFileArrivesAfterRotation() {
        val before = activity()
        before.visible()
        tapAddMap(before)
        val request = requestOf(before)
        val saved = Bundle().also(before.activityResultRegistry::onSaveInstanceState)

        val after = activity()
        after.activityResultRegistry.onRestoreInstanceState(saved)
        after.answer(request, file)
        rule.runOnUiThread { after.visible() }
        assertEquals(listOf(file), imported)
        assertEquals(Screen.SETTINGS to SettingsPage.MAPS, after.library.screen to after.settingsPage)
        assertEquals(Screen.MAP, before.library.screen)
    }

    /** Läuft schon eine Übernahme, ginge eine zweite Datei verloren: gleich zum Fortschritt. */
    @Test
    fun duringAnImportTheEntryLeadsToItsProgress() {
        val activity = activity()
        activity.maps.import(file)
        tapAddMap(activity)
        assertNull(shadowOf(activity).nextStartedActivityForResult)
        assertEquals(Screen.SETTINGS to SettingsPage.MAPS, activity.library.screen to activity.settingsPage)
    }

    /** „In der Nähe“ ohne Karte: Der Knopf führt zu „Karten und Daten“, nicht zur Übersicht. */
    @Test
    fun nearbyWithoutMapLeadsToMapsAndData() {
        val activity = activity()
        activity.search = SearchController(
            TestScope(), { error("keine Suche erwartet") },
            places = MapPlaces({ emptyList() }, { _, _ -> error("keine Ortsliste erwartet") }, { "" }, { null }),
        )
        activity.nearby = NearbyController(
            CoroutineScope(Dispatchers.Unconfined), read = { _, _, _, _ -> error("ohne Karte wird nicht gelesen") },
            maps = { emptyList() }, here = { null }, isOld = { false }, io = Dispatchers.Unconfined,
        )
        activity.location = LocationController(activity, engine, null) { null }
        activity.nearby.show(NearbyKind.FOOD)
        rule.show(1f) { activity.FindOverlay(PaddingValues(), saved = null, covered = false, requestLocation = {}) }
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Einstellungen öffnen"))
        rule.onNodeWithText("Einstellungen öffnen").performClick()
        rule.waitForIdle()
        assertEquals(false, activity.nearby.isOpen)
        assertEquals(Screen.SETTINGS to SettingsPage.MAPS, activity.library.screen to activity.settingsPage)
    }

    private inline fun <reified T> fake(crossinline answer: (String) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            answer(method.name) ?: if (method.returnType == Boolean::class.javaPrimitiveType) false else null
        } as T

    private val mapLocation = fake<MapLocation> { null }
    private val engine = fake<MapEngine> { if (it == "getView") View(context) else if (it == "getLocation") mapLocation else null }
}

package de.ctreitges.locuscraft.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.coordinates.CoordinateStyle
import de.ctreitges.locuscraft.map.MapViewMode
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Einstellungen (M3b Teil 3): Vorgaben wie vor M3b, dauerhaft gespeichert, additiv in einer eigenen Datei. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SettingsStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun withoutSavedValuesTheOldBehaviourStays() {
        val defaults = AppSettings(CoordinateStyle.DECIMAL, voice = true, keepScreenOn = true, keepScreenOnRecording = false,
            mapMode = MapViewMode.HIKING, strongRoutes = true, shadeHills = false)
        assertEquals(defaults, SettingsStore.load(context))
    }

    /** „Neustart“: gelesen wird frisch aus der Datei, nicht aus einem Objekt im Speicher. */
    @Test
    fun savedSettingsAreReadBack() {
        val chosen = AppSettings(CoordinateStyle.DEGREES_MINUTES_SECONDS, voice = false, keepScreenOn = false, keepScreenOnRecording = true,
            mapMode = MapViewMode.CYCLING, strongRoutes = false, shadeHills = true)
        SettingsStore.save(context, chosen)
        assertEquals(chosen, SettingsStore.load(context))
        val raw = context.getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE)
        assertEquals("DEGREES_MINUTES_SECONDS", raw.getString("coordinate_style", null))
    }

    @Test
    fun brokenStoredFormatFallsBackToDecimalAndKeepsTheRest() {
        context.getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE).edit()
            .putString("coordinate_style", "MGRS").putBoolean("voice", false).commit()
        assertEquals(AppSettings(CoordinateStyle.DECIMAL, voice = false, keepScreenOn = true), SettingsStore.load(context))
    }

    /** Daten-Erhalt: die vorhandene Datei `location` (Drehmodus, Erlaubnis-Frage) bleibt unberührt. */
    @Test
    fun savingDoesNotTouchOtherPreferenceFiles() {
        val location = context.getSharedPreferences("location", Context.MODE_PRIVATE)
        location.edit().putString("rotation_mode", "COURSE_UP").commit()
        SettingsStore.save(context, AppSettings(CoordinateStyle.DEGREES_MINUTES))
        assertEquals(mapOf("rotation_mode" to "COURSE_UP"), location.all)
    }
}

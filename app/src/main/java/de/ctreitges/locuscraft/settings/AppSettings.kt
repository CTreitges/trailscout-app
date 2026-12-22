package de.ctreitges.locuscraft.settings

import android.content.Context
import android.content.SharedPreferences
import de.ctreitges.locuscraft.coordinates.CoordinateStyle
import de.ctreitges.locuscraft.map.MapLook
import de.ctreitges.locuscraft.map.MapViewMode
import java.io.File

/**
 * Einstellungen des Nutzers (M3b Teil 3). Vorgaben = Verhalten vor M3b: dezimal, Ansagen an, Bildschirm bleibt während
 * der Navigation an. Einheiten bleiben metrisch (keine Einstellung).
 */
data class AppSettings(
    val coordinates: CoordinateStyle = CoordinateStyle.DECIMAL,
    /** Ansagen und Warnton der Navigation; aus = Navigation still (Anzeige läuft weiter). */
    val voice: Boolean = true,
    /** Bildschirm bleibt an, solange die Navigationsleiste zu sehen ist. */
    val keepScreenOn: Boolean = true,
    /** Bildschirm bleibt an, solange die App offen ist und aufzeichnet; ab Werk aus (Akku). */
    val keepScreenOnRecording: Boolean = false,
    /** OpenAndroMaps mit Elevate: Wanderwege oder Radwege im Vordergrund (TF-MAPVIEW). */
    val mapMode: MapViewMode = MapViewMode.HIKING,
    /** Markierte Wege kräftig zeichnen. */
    val strongRoutes: Boolean = true,
    /** Bergschatten; ab Werk aus: ohne Schatten 241 von 256 MB, zwei Gebiete brauchen rund 33 MB mehr (Mengentest, nicht auf dem Gerät). */
    val shadeHills: Boolean = false,
) {
    /** Aussehen der OpenAndroMaps-Karte mit den in [demDir] geladenen Höhengebieten [demAreas]. */
    fun mapLook(demDir: File, demAreas: List<String>): MapLook = MapLook.of(mapMode, strongRoutes, shadeHills, demDir, demAreas)
}

/**
 * Dauerhafte Ablage in einer eigenen SharedPreferences-Datei `settings` — additiv, berührt keine vorhandenen Daten
 * (Datenbank, Karten, Datei `location`). Übersteht Neustart und App-Update.
 */
// Context7: Android SharedPreferences (getSharedPreferences MODE_PRIVATE, edit().apply() schreibt asynchron auf Platte).
object SettingsStore {
    const val PREFS = "settings"
    private const val KEY_COORDINATES = "coordinate_style"
    private const val KEY_VOICE = "voice"
    private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
    private const val KEY_KEEP_SCREEN_ON_RECORDING = "keep_screen_on_recording"
    private const val KEY_MAP_MODE = "view_map_mode"
    private const val KEY_STRONG_ROUTES = "view_strong_routes"
    private const val KEY_SHADE_HILLS = "view_shade_hills"

    fun load(context: Context): AppSettings = read(prefs(context))

    fun save(context: Context, settings: AppSettings) {
        prefs(context).edit()
            .putString(KEY_COORDINATES, settings.coordinates.name)
            .putBoolean(KEY_VOICE, settings.voice)
            .putBoolean(KEY_KEEP_SCREEN_ON, settings.keepScreenOn)
            .putBoolean(KEY_KEEP_SCREEN_ON_RECORDING, settings.keepScreenOnRecording)
            .putString(KEY_MAP_MODE, settings.mapMode.name)
            .putBoolean(KEY_STRONG_ROUTES, settings.strongRoutes)
            .putBoolean(KEY_SHADE_HILLS, settings.shadeHills)
            .apply()
    }

    private fun read(p: SharedPreferences): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            coordinates = CoordinateStyle.fromName(p.getString(KEY_COORDINATES, null)),
            voice = p.getBoolean(KEY_VOICE, defaults.voice),
            keepScreenOn = p.getBoolean(KEY_KEEP_SCREEN_ON, defaults.keepScreenOn),
            keepScreenOnRecording = p.getBoolean(KEY_KEEP_SCREEN_ON_RECORDING, defaults.keepScreenOnRecording),
            mapMode = MapViewMode.fromName(p.getString(KEY_MAP_MODE, null)),
            strongRoutes = p.getBoolean(KEY_STRONG_ROUTES, defaults.strongRoutes),
            shadeHills = p.getBoolean(KEY_SHADE_HILLS, defaults.shadeHills),
        )
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

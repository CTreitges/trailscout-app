package de.ctreitges.locuscraft.map

import android.content.Context
import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Zuletzt gesehene Kartenansicht (Mitte und Zoom), damit die Karte beim nächsten Start dort aufgeht (TF-MAPCORE M3). Sie
 * liegt nur in den Einstellungen der App auf dem Gerät. Die Drehung gehört nicht dazu: „frei gedreht“ übersteht den
 * Start auch sonst nicht, und die übrigen Drehmodi drehen selbst.
 */
object LastMapView {
    private const val PREFS = "map_view"
    private const val KEY_LAST = "last"

    fun save(context: Context, position: MapPosition) {
        val text = encode(position) ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LAST, text).apply()
    }

    fun load(context: Context): MapPosition? = decode(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST, null))

    /** „Breite;Länge;Zoom“ in einem Wert, damit nie Teile zweier Ansichten zusammenkommen; null ohne Mitte. */
    fun encode(position: MapPosition): String? = position.center?.let { "${it.lat};${it.lon};${position.zoom}" }

    /**
     * null bei unlesbaren oder unmöglichen Werten: dann startet die Karte wie ohne gespeicherte Ansicht. Der Zoom wird
     * nur begrenzt: Mapsforge rundet die Kachelgröße und meldet auf dem Pixel 9 in der größten Stufe 19,067.
     */
    fun decode(text: String?): MapPosition? {
        val values = text?.split(';')?.map { it.toDoubleOrNull() ?: return null } ?: return null
        if (values.size != 3) return null
        val (lat, lon, zoom) = values
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0 || !zoom.isFinite()) return null
        return MapPosition(GeoPoint(lat, lon), zoom.coerceIn(0.0, MapZoom.MAX))
    }
}

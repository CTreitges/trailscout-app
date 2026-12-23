package de.ctreitges.locuscraft.map.mapsforge

import android.util.Log
import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.map.MapLook
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.map.MapViewMode
import org.mapsforge.core.graphics.GraphicFactory
import org.mapsforge.map.layer.hills.AdaptiveClasyHillShading
import org.mapsforge.map.layer.hills.DemFolderFS
import org.mapsforge.map.layer.hills.HillsRenderConfig
import org.mapsforge.map.layer.hills.MemoryCachingHgtReaderTileSource
import org.mapsforge.map.rendertheme.ExternalRenderTheme
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.XmlRenderThemeMenuCallback
import org.mapsforge.map.rendertheme.XmlRenderThemeStyleMenu
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import java.io.File
import java.io.FileNotFoundException

/**
 * Kartenstil der OpenAndroMaps-Karte: Elevate in der gewählten Ansicht „Wandern“ oder „Rad“ ([MapLook], TF-MAPVIEW),
 * oder — ohne übernommenen Elevate-Stil — der eingebaute Mapsforge-Stil, der keine Ansichten kennt. Elevate liegt nie im APK, der
 * Nutzer übernimmt die ZIP von openandromaps.org selbst.
 */
// Context7: Mapsforge (/mapsforge/mapsforge, 0.25.0) — Rendertheme-Menu.md: XmlRenderThemeMenuCallback.getCategories
// liefert die Kategorien der gewählten Ebene samt eingeschalteter Overlays; ExternalRenderTheme(File, Callback).
object MapsforgeTheme {
    const val CACHE_PREFIX = "oam-"
    private const val TAG = "TsMapsforge"

    fun of(theme: File?, look: MapLook): XmlRenderTheme {
        if (theme == null) return MapsforgeThemes.DEFAULT
        return try {
            ExternalRenderTheme(theme, ViewMenu(look))
        } catch (e: FileNotFoundException) { // Stil zwischen Liste und Anzeige gelöscht
            Log.w(TAG, "Stil fehlt: $theme", e)
            MapsforgeThemes.DEFAULT
        }
    }

    /** Ebene und Überlagerung „Betonte Routen“ im Stilmenü `elv-menu` von Elevate 5.7. */
    private fun layerId(mode: MapViewMode) = when (mode) {
        MapViewMode.HIKING -> "elv-hiking"
        MapViewMode.CYCLING -> "elv-cycling"
    }

    private fun strongRoutesId(mode: MapViewMode) = when (mode) {
        MapViewMode.HIKING -> "elv-h_s_routes"
        MapViewMode.CYCLING -> "elv-c_s_routes"
    }

    /**
     * Gewählte Ebene samt ihrer eingeschalteten Overlays, dazu auf Wunsch die betonten Routen; fehlt die Ebene (anderer
     * Stil), die Vorgabe des Menüs. Die betonten Routen ergänzen im Stil die normalen, sie ersetzen sie nicht.
     */
    internal class ViewMenu(private val look: MapLook) : XmlRenderThemeMenuCallback {
        override fun getCategories(style: XmlRenderThemeStyleMenu): Set<String> {
            val layer = style.getLayer(layerId(look.mode)) ?: style.getLayer(style.defaultValue) ?: return emptySet()
            val categories = layer.categories.toMutableSet()
            val strong = strongRoutesId(look.mode)
            layer.overlays.filter { it.isEnabled || (look.strongRoutes && it.id == strong) }.forEach { categories += it.categories }
            return categories
        }
    }

    /**
     * Bergschatten aus den geladenen Höhendaten, null ohne. Beide Stile sehen ihn auf Zoom 9 bis 17 vor. Ohne die
     * bikubische Verfeinerung (`false`): Sie vervierfachte den Speicher je Gebiet (gerechnet; ohne sie im Mengentest rund 17 MB).
     */
    // Context7: Mapsforge (/mapsforge/mapsforge, 0.25.0) — Hillshading; Signaturen aus mapsforge-map-0.25.0-sources.jar:
    // HillsRenderConfig(ShadeTileSource).indexOnThread, MemoryCachingHgtReaderTileSource(DemFolder, ShadingAlgorithm, GraphicFactory).
    fun hills(look: MapLook, graphics: GraphicFactory): HillsRenderConfig? = look.relief?.let { relief ->
        HillsRenderConfig(MemoryCachingHgtReaderTileSource(DemFolderFS(relief.dir), AdaptiveClasyHillShading(false), graphics)).indexOnThread()
    }

    /**
     * Kennung des Kachel-Caches: Teile (Name, Größe, Stand), Stil (Pfad, Stand) und Aussehen (Ansicht, kräftige Wege,
     * Höhendaten des Bergschattens). Einen neuen Ordner bekommt jede Karte ohnehin (`MapsforgeEngine.showMap` hängt die
     * Zeit an); die Kennung zeigt, zu welcher Karte er gehört. Die Kachelgröße steht nicht darin: Alte Kacheln liest
     * Mapsforge nie von der Platte, und die Größe bleibt gleich, solange die App läuft.
     */
    fun cacheId(oam: MapSource.OpenAndroMaps): String {
        val key = oam.files.joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" } +
            "#" + (oam.theme?.let { "${it.path}:${it.lastModified()}" } ?: "default") +
            "#" + oam.look.mode + ":" + oam.look.strongRoutes +
            "#" + (oam.look.relief?.let { r -> r.areas.joinToString("|") { "$it:${DemTile.file(r.dir, it).lastModified()}" } } ?: "flat")
        return CACHE_PREFIX + Integer.toHexString(key.hashCode())
    }
}

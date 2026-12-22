package de.ctreitges.locuscraft.map.mapsforge

import de.ctreitges.locuscraft.map.MapInfo
import de.ctreitges.locuscraft.map.MapLook
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.map.MapViewMode
import de.ctreitges.locuscraft.map.Relief
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mapsforge.map.rendertheme.XmlRenderThemeStyleMenu

/** Elevate in der Ansicht „Wandern“ oder „Rad“ (TF-MAPVIEW) und Kachel-Cache je Karte und Stil (Mapsforge Teil 2). */
class MapsforgeThemeTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** Stilmenü wie in Elevate 5.7 (`elv-menu`), stark gekürzt. */
    private fun elevateMenu(default: String = "elv-hiking") = XmlRenderThemeStyleMenu("elv-menu", "en", default).apply {
        val routes = createLayer("elv-h_routes", false, true).apply { addCategory("h_routes") }
        val waymarks = createLayer("elv-waymarks", false, false).apply { addCategory("waymarks") }
        createLayer("elv-hiking", true, true).apply {
            addCategory("hike")
            addCategory("nobike")
            addOverlay(routes)
            addOverlay(waymarks)
        }
        val strongHiking = createLayer("elv-h_s_routes", false, false).apply { addCategory("h_s_routes") }
        val strongCycling = createLayer("elv-c_s_routes", false, false).apply { addCategory("c_s_routes") }
        getLayer("elv-hiking").addOverlay(strongHiking)
        createLayer("elv-cycling", true, true).apply {
            addCategory("bike")
            addOverlay(strongCycling)
        }
    }

    private fun menu(mode: MapViewMode = MapViewMode.HIKING, strong: Boolean = false) = MapsforgeTheme.ViewMenu(MapLook(mode, strong))

    @Test
    fun cyclingShowsCycleRoutesInsteadOfHiking() {
        assertEquals(setOf("bike"), menu(MapViewMode.CYCLING).getCategories(elevateMenu()))
    }

    @Test
    fun strongRoutesBelongToTheChosenView() {
        assertEquals(setOf("hike", "nobike", "h_routes", "h_s_routes"), menu(strong = true).getCategories(elevateMenu()))
        assertEquals(setOf("bike", "c_s_routes"), menu(MapViewMode.CYCLING, strong = true).getCategories(elevateMenu()))
    }

    /** Alte Kacheln blieben sonst nach dem Umschalten stehen. */
    @Test
    fun cacheIdChangesWithViewAndShading() {
        val map = tmp.newFile("Germany-Mid.map")
        val dem = tmp.newFolder("dem")
        java.io.File(dem, "N50E006.hgt").writeBytes(ByteArray(2))
        java.io.File(dem, "N50E007.hgt").writeBytes(ByteArray(2))
        fun id(look: MapLook) = MapsforgeTheme.cacheId(MapSource.OpenAndroMaps(listOf(MapInfo(map, 0, null)), null, look))
        val looks = listOf(
            MapLook(), MapLook(MapViewMode.CYCLING), MapLook(strongRoutes = true),
            MapLook(relief = Relief(dem, listOf("N50E006"))), MapLook(relief = Relief(dem, listOf("N50E006", "N50E007"))),
        )
        assertEquals(looks.size, looks.map(::id).toSet().size)
        assertEquals(id(looks[3]), id(looks[3].copy()))
        val before = id(looks[3])
        java.io.File(dem, "N50E006.hgt").setLastModified(1_000_000) // Gebiet neu geladen
        assertNotEquals(before, id(looks[3]))
    }

    @Test
    fun shadingNeedsTheSwitchAndData() {
        val dem = tmp.newFolder("dem")
        fun relief(on: Boolean, areas: List<String>) = MapLook.of(MapViewMode.HIKING, false, on, dem, areas).relief
        assertEquals(null, relief(false, listOf("N50E006")))
        assertEquals(null, relief(true, emptyList()))
        assertEquals(Relief(dem, listOf("N50E006")), relief(true, listOf("N50E006")))
    }

    @Test
    fun hikingWithItsEnabledOverlays() {
        assertEquals(setOf("hike", "nobike", "h_routes"), menu().getCategories(elevateMenu()))
        // Auch wenn das Menü eine andere Vorgabe hätte: Wandern.
        assertEquals(setOf("hike", "nobike", "h_routes"), menu().getCategories(elevateMenu(default = "elv-cycling")))
    }

    @Test
    fun otherThemeWithoutHikingUsesItsDefault() {
        val menu = XmlRenderThemeStyleMenu("menu", "en", "car").apply { createLayer("car", true, true).addCategory("roads") }
        assertEquals(setOf("roads"), menu().getCategories(menu))
        assertEquals(emptySet<String>(), menu().getCategories(XmlRenderThemeStyleMenu("m", "en", "fehlt")))
    }

    @Test
    fun menuItselfIsNotChanged() {
        val menu = elevateMenu()
        menu().getCategories(menu)
        assertEquals(setOf("hike", "nobike"), menu.getLayer("elv-hiking").categories)
    }

    @Test
    fun cacheIdChangesWithMapsAndTheme() {
        val mid = tmp.newFile("Germany-Mid.map").apply { writeBytes(ByteArray(10)) }
        val north = tmp.newFile("Germany-North.map").apply { writeBytes(ByteArray(20)) }
        val theme = tmp.newFile("Elevate.xml")
        fun id(files: List<java.io.File>, withTheme: Boolean) =
            MapsforgeTheme.cacheId(MapSource.OpenAndroMaps(files.map { MapInfo(it, it.length(), null) }, if (withTheme) theme else null))
        val base = id(listOf(mid), withTheme = false)
        assertTrue(base.startsWith(MapsforgeTheme.CACHE_PREFIX))
        assertEquals(base, id(listOf(mid), withTheme = false))
        assertNotEquals(base, id(listOf(mid), withTheme = true))
        assertNotEquals(base, id(listOf(mid, north), withTheme = false))
        mid.writeBytes(ByteArray(11)) // neue Fassung derselben Teilkarte
        assertNotEquals(base, id(listOf(mid), withTheme = false))
    }
}

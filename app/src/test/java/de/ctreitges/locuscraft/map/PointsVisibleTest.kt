package de.ctreitges.locuscraft.map

import android.content.Context
import android.graphics.PointF
import android.os.Bundle
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.map.maplibre.MapLibreLayers
import de.ctreitges.locuscraft.map.maplibre.PointLayer
import de.ctreitges.locuscraft.map.mapsforge.MapsforgeStage
import de.ctreitges.locuscraft.points.ParkingSpot
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.LibraryController
import de.ctreitges.locuscraft.ui.ParkingController
import de.ctreitges.locuscraft.ui.PointEdit
import de.ctreitges.locuscraft.ui.RoomParkingPoints
import de.ctreitges.locuscraft.ui.library.UndoDelete
import de.ctreitges.locuscraft.ui.library.Undoable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sinh

/**
 * Der gewählte und der eben gespeicherte Punkt sind auf beiden Kartenarten immer zu sehen (data-and-guides.md Teil E):
 * vom Speichern über die Datenbank im Speicher bis zu dem, was die Karte zeichnet. Bei Mapsforge sind das die
 * Zeichenbefehle des nächsten Bildes. MapLibre zeichnet nur mit seiner nativen Bibliothek; geprüft wird hier, was es
 * zum Zeichnen bekommt. Echte Bilder zeigt erst die Abnahme.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.LEGACY) // zeichnet nicht, merkt sich aber jeden Zeichenbefehl
class PointsVisibleTest(private val kind: MapKind) {
    /** Eine Karte mit ihrer Punkt-Ebene. */
    private interface Map {
        /** Weltgröße in Bildpunkten. */
        val mapSize: Double

        /** Namen der gezeichneten Punkte an ihrer gespeicherten Stelle, der oberste zuletzt. */
        fun drawn(): List<String>

        /** Id des Punkts, den ein kurzer Tipp auf diese Stelle trifft. */
        fun tap(at: GeoPoint): Long?
        fun close()
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val lib = MemoryLibraryDao()
    private val stored get() = lib.data.value
    private var button: Undoable? = null
    private var library = newLibrary()
    private var map = newMap()

    private fun newLibrary() =
        LibraryController(context, CoroutineScope(Dispatchers.Unconfined), lib, undoDelete = UndoDelete(), onUndoable = { button = it }) {}

    private fun newMap(): Map = if (kind == MapKind.MAPSFORGE) Mapsforge() else MapLibre()

    @After fun close() = map.close()

    private inner class Mapsforge : Map {
        @Volatile private var picture = emptyList<String>()
        private val stage = MapsforgeStage { canvas, at ->
            val icons = ICON.findAll(shadowOf(canvas).description).map {
                PointF(it.groupValues[1].toFloat() + ICON_PX / 2f, it.groupValues[2].toFloat() + ICON_PX / 2f)
            }
            picture = icons.map { icon ->
                stored.points.firstOrNull { p -> at(p.spot).let { abs(it.x - icon.x) < 1.5f && abs(it.y - icon.y) < 1.5f } }?.name ?: "Symbol an falscher Stelle"
            }.toList()
        }.also { it.follow(lib, library.selected.id) }
        override val mapSize = stage.mapSize
        override fun drawn(): List<String> {
            stage.drawOn()
            return picture
        }
        override fun tap(at: GeoPoint): Long? {
            stage.drawOn()
            return stage.tap(at)
        }
        override fun close() = stage.close()
    }

    private inner class MapLibre : Map {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        private val layers = MapLibreLayers(context, ICON_PX, 72f).also { MapOverlays(it).sync(scope, lib, library.selected.id) }
        override val mapSize = 512.0 * (1 shl 14)

        private fun features(geoJson: String) = JSONObject(geoJson).getJSONArray("features").let { all ->
            List(all.length()) { i ->
                val at = all.getJSONObject(i).getJSONObject("geometry").getJSONArray("coordinates")
                all.getJSONObject(i).getJSONObject("properties").getLong("id") to GeoPoint(at.getDouble(1), at.getDouble(0))
            }
        }

        override fun drawn() = (features(layers.points.shown) + features(layers.points.shownOnTop)).map { (id, at) ->
            stored.points.firstOrNull { it.id == id && abs(it.lat - at.lat) < 1e-6 && abs(it.lon - at.lon) < 1e-6 }?.name ?: "Symbol an falscher Stelle"
        }

        private fun onScreen(p: GeoPoint) =
            PointF(((WebMercator.x(p.lon) - corner.first) * mapSize).toFloat(), ((WebMercator.y(p.lat) - corner.second) * mapSize).toFloat())

        /** Wie `queryRenderedFeatures`: je Ebene das nächste Symbol, dessen Quadrat die Stelle enthält. */
        override fun tap(at: GeoPoint): Long? {
            val finger = onScreen(at)
            return layers.points.idAt(finger, ::onScreen) { layerId ->
                val inLayer = if (layerId == PointLayer.LAYER_ID) layers.points.shown else layers.points.shownOnTop
                features(inLayer).map { (id, spot) -> id to onScreen(spot) }
                    .filter { (_, s) -> abs(s.x - finger.x) <= ICON_PX / 2 && abs(s.y - finger.y) <= ICON_PX / 2 }
                    .minByOrNull { (_, s) -> hypot(s.x - finger.x, s.y - finger.y) }?.first
            }
        }
        override fun close() = scope.cancel()
    }

    /** Ecke einer Rasterzelle nahe der Bildmitte (Zelle = Viertel-Symbol, IconCells) in Weltkoordinaten. */
    private val corner by lazy {
        val cell = ICON_PX / 4.0 / map.mapSize
        floor(WebMercator.x(MapsforgeStage.CENTER.lon) / cell) * cell to floor(WebMercator.y(MapsforgeStage.CENTER.lat) / cell) * cell
    }

    /** Stelle [dx] Bildpunkte rechts der Ecke; 0 bis 30 liegt in derselben Rasterzelle. */
    private fun place(dx: Int): GeoPoint {
        val x = corner.first + dx / map.mapSize
        val y = corner.second + 15 / map.mapSize
        return GeoPoint(Math.toDegrees(atan(sinh(PI * (1 - 2 * y)))), x * 360 - 180)
    }

    private val PointEntity.spot get() = GeoPoint(lat, lon)
    private fun folder(name: String, visible: Boolean = false) = runBlocking { lib.insertFolder(FolderEntity(name = name, visible = visible)) }
    private fun point(name: String, dx: Int, folderId: Long? = null, visible: Boolean = true): PointEntity = runBlocking {
        val at = place(dx)
        lib.point(lib.insertPoint(PointEntity(name = name, lat = at.lat, lon = at.lon, symbol = "PIN", folderId = folderId, visible = visible, createdAtMillis = 1)))!!
    }
    private fun named(name: String) = stored.points.single { it.name == name }
    private fun actions() = library.actions(onShowTrack = {}, onImportFile = {})

    /** Punkt aus der Liste öffnen und unverändert speichern. */
    private fun saveAgain(point: PointEntity) {
        actions().onEditPoint(point)
        val edit = library.pointEdit!!
        library.savePoint(edit, PointRules.form(edit.point, stored.folders.firstOrNull { it.id == point.folderId }?.name.orEmpty()))
    }

    private fun saveNew(name: String, dx: Int, folder: String = "") {
        library.startNewPoint(place(dx).lat, place(dx).lon, name)
        val edit = library.pointEdit!!
        library.savePoint(edit, PointRules.form(edit.point, folder))
    }

    /** Kurzer Tipp auf die Karte wie in MainActivity; ein geöffneter Punkt wird wieder geschlossen. */
    private fun tapMap(dx: Int) {
        library.tapMap(map.tap(place(dx)))
        library.cancelPointEdit()
    }

    private fun assertDrawn(what: String, vararg names: String) = assertEquals(what, names.toList(), map.drawn())
    private fun assertOnTop(what: String, name: String) = assertEquals("$what (gezeichnet: ${map.drawn()})", name, map.drawn().lastOrNull())

    @Test
    fun aChosenPointOfAHiddenFolderIsDrawnOnTopUntilTheChoiceEnds() {
        val mosel = folder("Mosel")
        val bank = point("Bank", 0, mosel)
        point("Quelle", 200, mosel)
        val hut = point("Hütte", 400)
        assertDrawn("vorher", "Hütte")

        saveAgain(bank)
        assertDrawn("gewählt: nur er kommt dazu", "Hütte", "Bank")
        tapMap(-300)
        assertDrawn("nach dem Tipp auf eine freie Stelle", "Hütte")

        saveAgain(bank)
        tapMap(400)
        assertEquals(hut.id, library.selected.id.value)
        assertDrawn("ein anderer Punkt ist gewählt, und er steht nur einmal da", "Hütte")
    }

    @Test
    fun aVisibleChosenPointIsDrawnOnceAndAboveNewerOnes() {
        val old = point("Alt", 3)
        point("Nachbar", 63)
        assertDrawn("vorher liegt der neuere oben", "Alt", "Nachbar")
        saveAgain(old)
        assertDrawn("einmal, und oben", "Nachbar", "Alt")
    }

    @Test
    fun aDeletedPointIsGoneAndUndoBringsItBack() {
        val bank = point("Bank", 0, folder("Mosel"))
        saveAgain(bank)
        assertDrawn("gewählt", "Bank")
        actions().onEditPoint(bank)
        library.deletePoint(library.pointEdit!!)
        assertDrawn("gelöscht")
        library.undo(button!!)
        assertDrawn("wieder da", "Bank")
    }

    /** Ausblenden gilt auch für den gewählten Punkt, der gerade gelöscht ist: „Rückgängig“ holt ihn in die Bibliothek, nicht auf die Karte. */
    @Test
    fun aFolderHiddenWhileItsPointIsDeletedStaysHiddenAfterUndo() {
        val bank = point("Bank", dx = 0, folderId = folder("Mosel", visible = true))
        point("Quelle", dx = 200)
        library.selected.select(bank.id)
        assertOnTop("gewählt", "Bank")
        library.deletePoint(PointEdit(bank, isNew = false))
        actions().onFolderVisible(stored.folders.single(), false)
        library.undo(button!!)
        assertEquals("wieder in der Bibliothek", listOf("Bank", "Quelle"), stored.points.map { it.name }.sorted())
        assertDrawn("der Ordner ist ausgeblendet", "Quelle")
    }

    /** Wird ein anderer Ordner ausgeblendet, bleibt der gelöschte Punkt gewählt. */
    @Test
    fun hidingAnotherFolderLeavesTheDeletedChosenPointAlone() {
        val bank = point("Bank", dx = 0, folderId = folder("Mosel"))
        val ahr = folder("Ahr", visible = true)
        library.selected.select(bank.id)
        library.deletePoint(PointEdit(bank, isNew = false))
        actions().onFolderVisible(stored.folders.single { it.id == ahr }, false)
        library.undo(button!!)
        assertDrawn("weiter gewählt", "Bank")
    }

    @Test
    fun theStoredVisibilityChangesOnlyWithTheButton() {
        folder("Mosel")
        point("Hütte", 400, stored.folders.single().id)
        saveNew("Bank", 0, folder = "Mosel")
        assertDrawn("gewählt", "Bank")
        assertFalse("der Ordner bleibt ausgeblendet", stored.folders.single().visible)
        saveAgain(point("Quelle", 200, visible = false))
        assertDrawn("gewählt", "Quelle")
        assertFalse("der Punkt bleibt ausgeblendet", named("Quelle").visible)

        saveAgain(named("Bank"))
        val show = checkNotNull(button) { "kein Knopf an der Meldung" }
        tapMap(-300)
        assertDrawn("ohne „Einblenden“ ist er danach wieder weg")
        library.undo(show)
        assertTrue(stored.folders.single().visible)
        assertDrawn("nach „Einblenden“ bleibt der Ordner da", "Hütte", "Bank")
    }

    @Test
    fun aSavedPointIsThereNextToAnOlderChosenOneAndInAHiddenFolder() {
        folder("Mosel")
        saveAgain(point("Alt", 3))
        saveNew("Neu", 27)
        assertOnTop("dicht neben dem gewählten älteren", "Neu")
        saveNew("Versteckt", 15, folder = "Mosel")
        assertOnTop("im ausgeblendeten Ordner", "Versteckt")
    }

    @Test
    fun pointHereIsThereNextToAnOlderChosenOne() {
        saveAgain(point("Alt", 3))
        library.quickPoints.add(place(27).lat, place(27).lon)
        val quick = library.quickPoints.last!!
        assertOnTop("nach „Punkt hier“", quick.saved.name)
        library.undo(quick)
        assertDrawn("nach „Rückgängig“", "Alt")
    }

    @Test
    fun aMovedPointIsThereAtItsNewPlaceAndAfterUndoAtTheOldOne() {
        for (hidden in listOf(false, true)) {
            val kindOf = if (hidden) "im ausgeblendeten Ordner" else "sichtbar"
            val name = if (hidden) "Versteckt" else "Offen"
            val from = if (hidden) 303 else 3
            val moved = point(name, from, if (hidden) folder("Mosel") else null)
            point("Nachbar vorher $hidden", from + 24)
            point("Nachbar nachher $hidden", from + 174)

            actions().onEditPoint(moved)
            library.mover.start(formChanged = false)
            library.onPlaced(place(from + 150))
            assertOnTop("verschoben, $kindOf", name)

            val back = button!!
            tapMap(-300)
            library.undo(back)
            assertEquals(place(from), named(name).spot)
            assertOnTop("wieder an der alten Stelle, $kindOf", name)
        }
    }

    /** „Verschieben“ und gleich „Liegt richtig“: Nichts ändert sich, zu sehen ist er trotzdem. */
    @Test
    fun aPointConfirmedAtItsOldPlaceIsThereToo() {
        val bank = point("Bank", 0, folder("Mosel"))
        actions().onEditPoint(bank)
        library.mover.start(formChanged = false)
        library.onPlaced(bank.spot)
        assertEquals(bank, named("Bank"))
        assertDrawn("ohne Schieben bestätigt", "Bank")
    }

    @Test
    fun aRememberedCarIsThereNextToAnOlderChosenOneAndInAHiddenFolder() {
        for (hidden in listOf(false, true)) {
            if (hidden) runBlocking { lib.setFolderVisible(stored.folders.single().id, false) }
            saveAgain(point("Alt $hidden", if (hidden) 303 else 3))
            ParkingSpot(context).forget()
            val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
            val parking = ParkingController(
                context.resources, scope, ParkingSpot(context), RoomParkingPoints(lib), onHidden = {}, onSaved = { library.selected.select(it) },
                now = { if (hidden) 1_764_613_930_000L else 1_764_610_330_000L },
            )
            parking.start()
            shadowOf(Looper.getMainLooper()).idle()
            parking.park(place(if (hidden) 327 else 27))
            assertOnTop("Parkplatz, Ordner ausgeblendet: $hidden", parking.car!!.name)
            scope.cancel()
        }
    }

    /** Der gewählte bleibt derselbe; nur seine Stelle in der Datenbank ändert sich. */
    @Test
    fun aHiddenChosenPointFollowsItsStoredPlace() {
        val bank = point("Bank", 0, folder("Mosel"))
        saveAgain(bank)
        assertDrawn("gewählt", "Bank")
        runBlocking { lib.updatePoint(place(200).let { bank.copy(lat = it.lat, lon = it.lon) }) }
        assertDrawn("an der neuen Stelle", "Bank")
    }

    @Test
    fun aTapHitsTheChosenPointBeforeItsNeighbour() {
        val old = point("Alt", 0)
        val neighbour = point("Nachbar", 45)
        assertEquals("vorher trifft es den näheren", neighbour.id, map.tap(place(45)))
        saveAgain(old)
        assertEquals("sein Symbol liegt oben", old.id, map.tap(place(45)))
        assertEquals("daneben ist der Nachbar zu treffen", neighbour.id, map.tap(place(75)))

        val hidden = point("Versteckt", 20, folder("Mosel"))
        saveAgain(hidden)
        assertEquals("im ausgeblendeten Ordner", hidden.id, map.tap(place(0)))
        library.tapMap(map.tap(place(0)))
        assertEquals("und der Tipp öffnet ihn", "Versteckt", library.pointEdit?.point?.name)
    }

    @Test
    fun turningThePhoneKeepsTheChosenPoint() {
        saveAgain(point("Bank", 0, folder("Mosel")))
        val saved = Bundle().also(library::saveState)
        map.close()
        library = newLibrary().apply { restoreState(saved) }
        map = newMap()
        assertDrawn("nach dem Neuaufbau", "Bank")
    }

    @Test
    fun hidingAPointOrItsFolderEndsTheChoice() {
        val eifel = folder("Eifel", visible = true)
        val other = folder("Mosel", visible = true)
        val bank = point("Bank", 0, eifel)
        saveAgain(bank)
        actions().onFolderVisible(stored.folders.single { it.id == other }, false)
        assertNotNull("ein anderer Ordner ändert nichts", library.selected.id.value)
        actions().onFolderVisible(stored.folders.single { it.id == eifel }, false)
        assertDrawn("Ordner ausgeblendet")

        val hut = point("Hütte", 200)
        saveAgain(hut)
        actions().onPointVisible(hut, false)
        assertDrawn("Punkt ausgeblendet")
    }

    @Test
    fun showOnTheMapChoosesThePoint() {
        val old = point("Alt", 3)
        point("Nachbar", 27)
        assertOnTop("vorher", "Nachbar")
        actions().onEditPoint(old)
        assertOnTop("nur geöffnet", "Nachbar")
        library.showOnMap.goToPoint(old.id)
        assertOnTop("„Auf der Karte zeigen“", "Alt")
    }

    companion object {
        private const val ICON_PX = MapsforgeStage.ICON_PX
        private val ICON = Regex("""Bitmap \(120 x 120\) at \((-?[\d.]+),(-?[\d.]+)\)""")

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun kinds() = MapKind.entries.map { arrayOf<Any>(it) }
    }
}

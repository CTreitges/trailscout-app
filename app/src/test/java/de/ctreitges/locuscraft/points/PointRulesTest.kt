package de.ctreitges.locuscraft.points

import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.recording.LiveFormat
import org.junit.Assert.assertEquals
import org.junit.Test

class PointRulesTest {
    private val base = PointRules.newPoint(lat = 50.33, lon = 6.95, name = "Punkt 01.12.2026 22:50", nowMillis = 42)

    @Test
    fun newPointStartsWithPinAndPosition() {
        assertEquals("PIN", base.symbol)
        assertEquals(50.33, base.lat, 0.0)
        assertEquals(6.95, base.lon, 0.0)
        assertEquals(42L, base.createdAtMillis)
        assertEquals(true, base.visible)
    }

    /** Das Ziel aus dem Höhenprofil bringt seinen Anzeigetext als Namen mit; gespeichert und exportiert wird er wie getippt. */
    @Test
    fun nameFromTheDisplayIsStoredWithNormalSpaces() {
        val name = "Höhenprofil: ${LiveFormat.distance(1_200.0)} ab Start"
        assertEquals("Höhenprofil: 1,20 km ab Start", PointRules.newPoint(50.33, 6.95, name, nowMillis = 42).name)
    }

    @Test
    fun applyTrimsAndStoresSymbolName() {
        val p = PointRules.apply(base, PointForm("  Quelle ", PointSymbol.WATER, " frisch\n", "Eifel"), folderId = 7)
        assertEquals("Quelle", p.name)
        assertEquals("WATER", p.symbol)
        assertEquals("frisch", p.note)
        assertEquals(7L, p.folderId)
        assertEquals(base.lat, p.lat, 0.0)
    }

    @Test
    fun emptyNameKeepsSuggestion() {
        val p = PointRules.apply(base, PointForm("   ", PointSymbol.STAR, "", ""), folderId = null)
        assertEquals("Punkt 01.12.2026 22:50", p.name)
    }

    private val eifel = FolderEntity(id = 1, name = "Eifel")
    private val mosel = FolderEntity(id = 2, name = "Mosel")

    @Test
    fun defaultFolderWhenEditingIsOwnFolderOrNone() {
        val inMosel = base.copy(id = 5, folderId = 2)
        assertEquals("Mosel", PointRules.defaultFolder(inMosel, isNew = false, lastPoint = null, listOf(eifel, mosel), "Meine Punkte"))
        assertEquals("", PointRules.defaultFolder(base.copy(id = 5), isNew = false, lastPoint = inMosel, listOf(eifel, mosel), "Meine Punkte"))
    }

    @Test
    fun defaultFolderForNewPointFollowsLastPoint() {
        val last = base.copy(id = 9, folderId = 1)
        assertEquals("Eifel", PointRules.defaultFolder(base, isNew = true, lastPoint = last, listOf(eifel, mosel), "Meine Punkte"))
        // zuletzt bewusst ohne Ordner gespeichert → wieder ohne Ordner
        assertEquals("", PointRules.defaultFolder(base, isNew = true, lastPoint = last.copy(folderId = null), listOf(eifel), "Meine Punkte"))
    }

    @Test
    fun newPointIsNotPrefilledIntoHiddenFolder() {
        // Container-Befund: neuer Punkt landete im ausgeblendeten Ordner des letzten Punkts und war unsichtbar.
        val hidden = mosel.copy(visible = false)
        val last = base.copy(id = 9, folderId = 2)
        assertEquals("Meine Punkte", PointRules.defaultFolder(base, isNew = true, lastPoint = last, listOf(eifel, hidden), "Meine Punkte"))
        // Bearbeiten behält den eigenen (auch ausgeblendeten) Ordner
        assertEquals("Mosel", PointRules.defaultFolder(last, isNew = false, lastPoint = null, listOf(eifel, hidden), "Meine Punkte"))
    }

    /** Ist auch „Meine Punkte“ ausgeblendet, bleibt der Ordner leer: Punkte ohne Ordner stehen immer auf der Karte. */
    @Test
    fun newPointIsNeverPrefilledIntoAHiddenFolder() {
        val own = FolderEntity(id = 3, name = "meine punkte", visible = false) // Groß und klein zählt beim Speichern nicht
        val hidden = mosel.copy(visible = false)
        val folders = listOf(eifel, hidden, own)
        fun folder(last: Long?) =
            PointRules.defaultFolder(base, isNew = true, lastPoint = last?.let { base.copy(id = 9, folderId = it) }, folders, "Meine Punkte")
        assertEquals("erster Punkt", "", folder(last = null))
        assertEquals("letzter Punkt in einem ausgeblendeten Ordner", "", folder(last = 2))
        assertEquals("letzter Punkt in „Meine Punkte“", "", folder(last = 3))
        assertEquals("Ordner des letzten Punkts steht nicht in der Liste", "", folder(last = 77))
        assertEquals("sichtbarer Ordner bleibt", "Eifel", folder(last = 1))
    }

    @Test
    fun defaultFolderForFirstPointIsFallback() {
        assertEquals("Meine Punkte", PointRules.defaultFolder(base, isNew = true, lastPoint = null, emptyList(), "Meine Punkte"))
        // Ordnerliste noch nicht geladen → kurz die Vorgabe
        assertEquals("Meine Punkte", PointRules.defaultFolder(base.copy(folderId = 1), isNew = false, lastPoint = null, emptyList(), "Meine Punkte"))
    }

    @Test
    fun formRoundTripAndUnknownSymbolBecomesPin() {
        val p = base.copy(symbol = "UNBEKANNT", note = "n")
        assertEquals(PointForm(base.name, PointSymbol.PIN, "n", "Eifel"), PointRules.form(p, "Eifel"))
        assertEquals(PointSymbol.VIEW, PointSymbol.of("VIEW"))
    }
}

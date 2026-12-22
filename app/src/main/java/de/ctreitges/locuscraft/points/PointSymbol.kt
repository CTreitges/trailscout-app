package de.ctreitges.locuscraft.points

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.track.Measure

/**
 * Eigene, einfache Symbolauswahl für Punkte: Material Symbols Rounded (res/drawable/ic_*.xml, Apache 2.0), dieselben
 * Symbole in Listen, Kacheln und auf der Karte. Gespeichert wird der Name ([PointEntity.symbol]) — die Namen bleiben,
 * nur die Darstellung wechselt (IconResourcesTest). Unbekannte Namen (z. B. aus späteren Importen) werden zu [PIN].
 */
enum class PointSymbol(@DrawableRes val icon: Int, @StringRes val label: Int) {
    PIN(R.drawable.ic_location_on, R.string.symbol_pin),
    STAR(R.drawable.ic_star, R.string.symbol_star),
    FLAG(R.drawable.ic_flag, R.string.symbol_flag),
    HOUSE(R.drawable.ic_home, R.string.symbol_house),
    PARKING(R.drawable.ic_local_parking, R.string.symbol_parking),
    FOOD(R.drawable.ic_restaurant, R.string.symbol_food),
    WATER(R.drawable.ic_water_drop, R.string.symbol_water),
    VIEW(R.drawable.ic_landscape, R.string.symbol_view),
    CHURCH(R.drawable.ic_church, R.string.symbol_church),
    TREE(R.drawable.ic_park, R.string.symbol_tree),
    CAMERA(R.drawable.ic_photo_camera, R.string.symbol_camera),
    DANGER(R.drawable.ic_warning, R.string.symbol_danger),
    ;

    companion object {
        fun of(name: String): PointSymbol = entries.firstOrNull { it.name == name } ?: PIN
    }
}

/** Eingaben im Punkt-Bildschirm. */
data class PointForm(val name: String, val symbol: PointSymbol, val note: String, val folder: String)

/** Anlegen und Bearbeiten als reine Funktionen; die Activity schreibt das Ergebnis in die Datenbank. */
object PointRules {
    /** Vorbelegung für einen neuen Punkt bzw. aus einem vorhandenen. */
    fun form(point: PointEntity, folderName: String) = PointForm(point.name, PointSymbol.of(point.symbol), point.note, folderName)

    /** Leerer Name behält [fallbackName] (neuer Punkt: Vorschlag, Bearbeiten: alter Name); Ränder werden abgeschnitten. */
    fun apply(base: PointEntity, form: PointForm, folderId: Long?, fallbackName: String = base.name): PointEntity = base.copy(
        name = form.name.trim().ifEmpty { fallbackName },
        symbol = form.symbol.name,
        note = form.note.trim(),
        folderId = folderId,
    )

    /**
     * Der Punkt, dessen Ordner ein neuer übernimmt: der zuletzt angelegte eigene. Was „Hier parke ich“ anlegt, zählt nicht,
     * erkannt am Zeichen (auch nach dem Umbenennen des Ordners) oder am Ordner [parkingFolder]. Wer alte Parkplätze samt
     * Ordner löscht, verlöre sonst eigene Punkte mit.
     */
    fun lastOwnPoint(points: List<PointEntity>, folders: List<FolderEntity>, parkingFolder: String): PointEntity? {
        val parking = folders.filter { it.name.equals(parkingFolder, ignoreCase = true) }.map { it.id }
        return points.filter { it.symbol != PointSymbol.PARKING.name && it.folderId !in parking }.maxByOrNull { it.id }
    }

    /**
     * Ordner-Vorbelegung im Punkt-Bildschirm: beim Bearbeiten der eigene Ordner; bei einem neuen Punkt der Ordner des
     * zuletzt angelegten eigenen Punkts ([lastOwnPoint]; auch „ohne Ordner“ = leer), außer er ist ausgeblendet; gibt es noch keinen Punkt
     * oder ist der Ordner ausgeblendet, [fallback] („Meine Punkte“). Ist auch der ausgeblendet: leer, denn Punkte ohne
     * Ordner sind immer auf der Karte. Ein neuer Punkt landet so nie ungefragt unsichtbar.
     */
    fun defaultFolder(
        point: PointEntity,
        isNew: Boolean,
        lastPoint: PointEntity?,
        folders: List<FolderEntity>,
        fallback: String,
    ): String {
        // Groß und klein wie beim Speichern (LibraryDao.folderId).
        val usual = if (folders.any { it.name.equals(fallback, ignoreCase = true) && !it.visible }) "" else fallback
        val folderId = when {
            !isNew -> point.folderId
            lastPoint == null -> return usual
            else -> lastPoint.folderId
        }
        if (folderId == null) return ""
        // Ordnerliste evtl. noch nicht geladen: kurz die Vorgabe, der Bildschirm zieht nach (rememberSaveable-Schlüssel).
        val folder = folders.firstOrNull { it.id == folderId } ?: return usual
        return if (isNew && !folder.visible) usual else folder.name
    }

    fun newPoint(lat: Double, lon: Double, name: String, nowMillis: Long) = PointEntity(
        name = Measure.plain(name),
        lat = lat,
        lon = lon,
        symbol = PointSymbol.PIN.name,
        createdAtMillis = nowMillis,
    )
}

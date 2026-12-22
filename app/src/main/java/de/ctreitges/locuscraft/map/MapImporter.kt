package de.ctreitges.locuscraft.map

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Ergebnis eines Kartenimports: die neue Datei oder der Grund, warum es nicht ging. */
sealed interface MapImport {
    /** PMTiles-Karte. */
    data class Ok(val file: File) : MapImport

    /**
     * OpenAndroMaps-Teil(e) aus einer ZIP oder einer losen `.map`-Datei. [skipped]: ein späterer Eintrag der ZIP scheiterte
     * aus diesem Grund — die Teile davor sind vollständig geprüft und übernommen, der Rest fehlt.
     */
    data class OamParts(val files: List<File>, val skipped: MapImportError? = null) : MapImport

    /** Elevate-Stil, entpackt in diesen Ordner. */
    data class Theme(val dir: File) : MapImport

    data class Failed(val reason: MapImportError) : MapImport
}

/**
 * NOT_PMTILES: keine Kartendatei; RASTER: Bildkacheln; UNSUPPORTED: andere Kachelart, die der Stil nicht zeichnet (z. B.
 * unbekannt, MLT); NO_SPACE: zu wenig freier Speicher; TOO_LARGE: PMTiles-Karte über [MapImporter.MAX_PMTILES_BYTES];
 * BROKEN_ZIP: ZIP kaputt oder unvollständig; NO_MAP_IN_ZIP: ZIP ohne Karte und ohne Elevate-Stil; UNSAFE_ZIP:
 * unzulässige Pfade oder unplausible Größe (Bedrohungsmodell T2); CANCELLED: der Nutzer hat abgebrochen.
 */
enum class MapImportError { NOT_PMTILES, RASTER, UNSUPPORTED, READ_FAILED, NO_SPACE, TOO_LARGE, BROKEN_ZIP, NO_MAP_IN_ZIP, UNSAFE_ZIP, CANCELLED }

/** Art einer Kartendatei, am Inhalt erkannt (so verteilt sie [MapImporter.importInto]). */
enum class MapFileKind { PMTILES, OAM_MAP, ZIP }

/**
 * Was die Rückfrage vor einem Karten-Import von außen zeigt (TS-SEC-01). [replacedMap]: Titel der vorhandenen Karte
 * bzw. Teilkarte, die der Import ersetzt, soweit vorab bekannt (bei einer ZIP nur aus dem ersten Eintrag).
 * [mayReplaceMore]: ZIP, deren weitere Einträge vorhandene Teilkarten gleichen Namens oder den Elevate-Stil ersetzen
 * können — das zeigt erst das Entpacken.
 */
data class MapImportPreview(val kind: MapFileKind, val replacedMap: String? = null, val mayReplaceMore: Boolean = false)

/** Ordner der Kartendateien: PMTiles, OpenAndroMaps-Teile, Stile. */
data class MapDirs(val pmtiles: File, val oam: File, val themes: File)

/**
 * Übernimmt eine vom Nutzer gewählte Kartendatei in den App-Ordner (MapLibre und Mapsforge brauchen einen Dateipfad).
 * Die Art erkennt der Import am Inhalt, nicht am Namen: PMTiles-Kopf, ZIP („PK“, OpenAndroMaps-Karte oder
 * Elevate-Stil, [OamImporter]) oder Mapsforge-Kopf (lose `.map`).
 */
object MapImporter {
    fun mapsDir(context: Context): File = File(context.filesDir, "maps").apply { mkdirs() }

    /** OpenAndroMaps-Teile; nicht in [mapsDir], damit die PMTiles-Liste sie nicht sieht. */
    fun oamDir(context: Context): File = File(context.filesDir, "oam").apply { mkdirs() }

    fun themesDir(context: Context): File = File(context.filesDir, "themes").apply { mkdirs() }

    fun dirs(context: Context) = MapDirs(mapsDir(context), oamDir(context), themesDir(context))

    private val ZIP_MAGIC = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4)

    /** Größte PMTiles-Karte, die übernommen wird (wie [OamImporter.MAX_MAP_BYTES]): darüber ist es kein Regionsausschnitt. */
    const val MAX_PMTILES_BYTES = OamImporter.MAX_MAP_BYTES

    /**
     * Fremde Dateianbieter (Cloud, USB) können bei Abfrage oder Lesen beliebige Laufzeitfehler werfen (Zugriff
     * abgelaufen, Datei weg); die enden als Lesefehler statt als Absturz. [monitor] zählt mit und kann abbrechen.
     */
    suspend fun import(context: Context, uri: Uri, shared: Boolean = false, monitor: ImportMonitor = ImportMonitor()): MapImport = withContext(Dispatchers.IO) {
        val open = { context.contentResolver.openInputStream(uri)?.let { monitor.watch(it, fileSize(context, uri)) } }
        try {
            if (shared) {
                // Geteilte Datei: nur nach der Rückfrage, mit dem dort gezeigten Namen und derselben Art ([confirmShared]).
                val ok = takeConfirmed(uri.toString()) ?: return@withContext MapImport.Failed(MapImportError.READ_FAILED)
                importInto(dirs(context), ok.displayName, shared, expected = ok.kind, open = open)
            } else {
                importInto(dirs(context), displayName(context, uri), shared, open = open)
            }
        } catch (e: RuntimeException) {
            MapImport.Failed(MapImportError.READ_FAILED)
        }
    }

    /**
     * Was die Rückfrage vor einem geteilten Import gezeigt hat (TS-SEC-01). Der Import liest den fremden Dateianbieter
     * ein zweites Mal; damit er nichts anderes ersetzt als angekündigt, nimmt er den Namen von hier und lehnt eine
     * andere Dateiart ab. Lebt nur im Prozess.
     */
    internal data class Confirmed(val source: String, val displayName: String?, val kind: MapFileKind)

    @Volatile private var confirmed: Confirmed? = null

    /** „Übernehmen“ in der Rückfrage: nur die so bestätigte Datei [source] (Uri als Text) geht durch [import] mit `shared = true`. */
    fun confirmShared(source: String, displayName: String?, kind: MapFileKind) = synchronized(this) {
        confirmed = Confirmed(source, displayName, kind)
    }

    /** Bestätigung für [source] abholen, null ohne passende Rückfrage. Sie gilt für einen Import. */
    internal fun takeConfirmed(source: String): Confirmed? = synchronized(this) {
        confirmed?.takeIf { it.source == source }?.also { confirmed = null }
    }

    /**
     * Datei aus [open] nach ihrer Art übernehmen. [shared] = aus „Teilen“: eine PMTiles-Datei ohne passende Endung
     * bekommt sie ([MapFiles.sharedMapName]). Nur PMTiles prüft vorab den Namen. [expected]: die Art aus der Rückfrage;
     * liefert der Anbieter jetzt eine andere, wird nichts übernommen.
     */
    fun importInto(
        dirs: MapDirs,
        displayName: String?,
        shared: Boolean = false,
        freeSpace: (File) -> Long = File::getUsableSpace,
        expected: MapFileKind? = null,
        open: () -> InputStream?,
    ): MapImport {
        val input = try {
            open()?.buffered()
        } catch (e: IOException) {
            null
        } ?: return MapImport.Failed(MapImportError.READ_FAILED)
        return try {
            input.use {
                it.mark(MapsforgeHeader.MAGIC.length)
                val head = it.readNBytes(MapsforgeHeader.MAGIC.length)
                it.reset()
                val kind = kindOf(head)
                if (expected != null && kind != expected) return MapImport.Failed(MapImportError.READ_FAILED)
                when (kind) {
                    MapFileKind.ZIP -> OamImporter.importZip(dirs.oam, dirs.themes, it, freeSpace)
                    MapFileKind.OAM_MAP -> OamImporter.importMapFile(dirs.oam, displayName, it, freeSpace)
                    MapFileKind.PMTILES -> importInto(dirs.pmtiles, if (shared) MapFiles.sharedMapName(displayName) else displayName, freeSpace) { it }
                }
            }
        } catch (e: IOException) {
            MapImport.Failed(readError(e))
        } catch (e: SecurityException) { // Zugriff auf die gewählte Datei entzogen
            MapImport.Failed(MapImportError.READ_FAILED)
        }
    }

    /**
     * Kopiert die PMTiles-Datei aus [open] unter einem sicheren Namen nach [dir]. Der Strom kann von einem fremden
     * Dateianbieter kommen und beliebig lang sein (TS-SEC-02), darum wird zuerst nur der Kopf gelesen und geprüft: Art,
     * Größe laut Kopf gegen [MAX_PMTILES_BYTES] und gegen den freien Platz ([OamImporter.RESERVE_BYTES] bleibt frei;
     * [freeSpace] ist im Test fest). Kopiert wird höchstens die Größe laut Kopf. Jeder Import schreibt in eine eigene
     * Zwischendatei, die am Ende umbenannt (ersetzt eine gleichnamige Karte in einem Schritt) oder bei jedem Fehler
     * gelöscht wird — auch bei Lesefehlern, die nicht als Absturz enden dürfen.
     */
    fun importInto(dir: File, displayName: String?, freeSpace: (File) -> Long = File::getUsableSpace, open: () -> InputStream?): MapImport {
        val name = MapFiles.targetName(displayName) ?: return MapImport.Failed(MapImportError.NOT_PMTILES)
        var part: File? = null
        try {
            val input = open() ?: return MapImport.Failed(MapImportError.READ_FAILED)
            return input.use {
                val head = input.readNBytes(PmtilesHeader.SIZE)
                val info = PmtilesHeader.read(head) ?: return MapImport.Failed(MapImportError.NOT_PMTILES)
                if (info.isRaster) return MapImport.Failed(MapImportError.RASTER)
                if (!info.isVector) return MapImport.Failed(MapImportError.UNSUPPORTED)
                val size = PmtilesHeader.declaredBytes(head) ?: return MapImport.Failed(MapImportError.NOT_PMTILES)
                if (size > MAX_PMTILES_BYTES) return MapImport.Failed(MapImportError.TOO_LARGE)
                if (freeSpace(dir) - size < OamImporter.RESERVE_BYTES) return MapImport.Failed(MapImportError.NO_SPACE)
                val file = File.createTempFile("import-", MapFiles.PART_EXTENSION, dir).also { part = it }
                val error = file.outputStream().use { out ->
                    out.write(head)
                    OamImporter.copyLimited(input, out, size - head.size, dir, freeSpace)
                }
                // Mehr Bytes, als der Kopf angibt (copyLimited meldet das als Größenbombe): keine gültige PMTiles-Datei.
                if (error != null) return MapImport.Failed(if (error == MapImportError.UNSAFE_ZIP) MapImportError.NOT_PMTILES else error)
                val target = File(dir, name)
                if (!file.renameTo(target)) return MapImport.Failed(MapImportError.READ_FAILED)
                MapImport.Ok(target.apply { setLastModified(System.currentTimeMillis()) })
            }
        } catch (e: IOException) {
            return MapImport.Failed(readError(e))
        } catch (e: SecurityException) { // Zugriff auf die gewählte Datei entzogen
            return MapImport.Failed(MapImportError.READ_FAILED)
        } finally {
            part?.delete() // nach erfolgreichem Umbenennen gibt es sie nicht mehr
        }
    }

    private fun readError(e: IOException) = if (e is ImportCancelled) MapImportError.CANCELLED else MapImportError.READ_FAILED

    /** Art der Datei aus ihren ersten Bytes: ZIP („PK“), Mapsforge-Kennung, sonst der PMTiles-Weg (der den Kopf selbst prüft). */
    private fun kindOf(head: ByteArray): MapFileKind = when {
        head.size >= ZIP_MAGIC.size && head.copyOf(ZIP_MAGIC.size).contentEquals(ZIP_MAGIC) -> MapFileKind.ZIP
        MapsforgeHeader.isMapsforge(head) -> MapFileKind.OAM_MAP
        else -> MapFileKind.PMTILES
    }

    /**
     * Vorschau für die Rückfrage vor einem geteilten Karten-Import (TS-SEC-01): Art der Datei und was der Import
     * ersetzen würde. Verteilt wie [importInto] mit `shared = true`, liest aber nur den Anfang von [open] (Kennung, bei
     * einer ZIP den ersten Eintragsnamen) und schreibt nichts. null: nicht lesbar — fremde Dateianbieter können auch
     * beliebige Laufzeitfehler werfen. Der Import danach liest den Anbieter erneut; [confirmShared] bindet ihn an
     * Namen und Art von hier.
     */
    fun preview(dirs: MapDirs, displayName: String?, open: () -> InputStream?): MapImportPreview? = try {
        open()?.buffered()?.use { input ->
            input.mark(MapsforgeHeader.MAGIC.length)
            val head = input.readNBytes(MapsforgeHeader.MAGIC.length)
            input.reset()
            when (kindOf(head)) {
                MapFileKind.ZIP -> {
                    val first = OamImporter.firstFileName(input)?.let(MapFiles::oamTargetName)
                    val elevate = File(File(dirs.themes, OamImporter.ELEVATE_DIR), OamImporter.ELEVATE_FILE).isFile
                    MapImportPreview(MapFileKind.ZIP, existingTitle(dirs.oam, first), mayReplaceMore = elevate || MapFiles.oamParts(dirs.oam).isNotEmpty())
                }
                MapFileKind.OAM_MAP -> MapImportPreview(MapFileKind.OAM_MAP, existingTitle(dirs.oam, MapFiles.oamTargetName(displayName)))
                MapFileKind.PMTILES -> MapImportPreview(MapFileKind.PMTILES, existingTitle(dirs.pmtiles, MapFiles.targetName(MapFiles.sharedMapName(displayName))))
            }
        }
    } catch (e: IOException) {
        null
    } catch (e: RuntimeException) {
        null
    }

    /** Titel der Karte [name] in [dir], wenn es sie schon gibt (ein Import gleichen Namens ersetzt sie). */
    private fun existingTitle(dir: File, name: String?): String? =
        name?.let { File(dir, it) }?.takeIf { it.isFile }?.let { MapInfo(it, it.length(), null).title }

    /** Größe laut Anbieter, null ohne Angabe; nur für den Fortschritt, die Grenzen prüft der Import selbst. */
    private fun fileSize(context: Context, uri: Uri): Long? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    } catch (e: RuntimeException) {
        null
    }

    private fun displayName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
}

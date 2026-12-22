package de.ctreitges.locuscraft.map

import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * Übernimmt OpenAndroMaps-Dateien von openandromaps.org (Goal 2026-12-08-trailscout-mapsforge, Teil 2):
 * - ZIP mit einer oder mehreren `.map`-Dateien (die Länder-Downloads) → Teile in [oamDir],
 * - ZIP des Stils Elevate (`Elevate.xml` mit Ordner `ele-res/`) → Ordner [ELEVATE_DIR] in [themesDir],
 * - eine lose `.map`-Datei → Teil in [oamDir].
 *
 * Alles läuft streamend in einem Durchgang: keine Kopie der ZIP, darum braucht der Import höchstens die entpackte
 * Größe an Platz. Bedrohungen fremder ZIP-Dateien (je eine Prüfung im Test `OamImporterTest`):
 * - Zip-Slip: Pfade mit „..“, absolute Pfade, Rückstriche und Laufwerksbuchstaben → [MapImportError.UNSAFE_ZIP];
 *   Kartennamen nimmt die App nur aus dem letzten Pfadteil ([MapFiles.oamTargetName]).
 * - Größenbombe: mehr Bytes als im Eintrag angegeben, Karte über [MAX_MAP_BYTES], Stil über [MAX_THEME_BYTES] bzw.
 *   [MAX_THEME_ENTRIES] Einträge → [MapImportError.UNSAFE_ZIP]. Beim Stil gilt das nur, wenn keine Karte folgt: vor der
 *   ersten `.map` kann auch eine Begleitdatei (.poi) liegen, die die Stil-Grenzen reißt.
 * - Speicher voll: vor dem Schreiben angegebene Größe + [RESERVE_BYTES] gegen den freien Platz, beim Schreiben alle
 *   [SPACE_CHECK_BYTES] erneut → [MapImportError.NO_SPACE].
 * - Kaputte oder abgeschnittene ZIP (Prüfsumme, Ende fehlt) → [MapImportError.BROKEN_ZIP].
 * Jede Zwischendatei bzw. jeder Zwischenordner endet auf `.part` und wird bei jedem Fehler gelöscht.
 */
object OamImporter {
    /** Unterordner des Elevate-Stils in [themesDir]; die Stildatei darin heißt [ELEVATE_FILE]. */
    const val ELEVATE_DIR = "elevate"
    const val ELEVATE_FILE = "Elevate.xml"

    /** So viel Platz bleibt nach dem Import mindestens frei (Android und andere Apps brauchen ihn). */
    const val RESERVE_BYTES = 200L * 1_000_000
    const val MAX_MAP_BYTES = 16L * 1_000_000_000 // größter OAM-Teil ≈ 4 GB; alles darüber ist kein Länderteil
    const val MAX_THEME_BYTES = 64L * 1_000_000 // Elevate 5.7: 2,2 MB entpackt
    const val MAX_THEME_ENTRIES = 5_000 // Elevate 5.7: 504 Einträge
    const val SPACE_CHECK_BYTES = 64L * 1_000_000
    private const val BUFFER = 256 * 1024
    private const val PREVIEW_BYTES = 64 * 1024

    /**
     * ZIP aus [input] übernehmen (der Aufrufer hat sie an „PK“ erkannt). [freeSpace] = freier Platz im Ordner
     * (Standard `usableSpace`; im Test fest).
     */
    fun importZip(oamDir: File, themesDir: File, input: InputStream, freeSpace: (File) -> Long = File::getUsableSpace): MapImport {
        val maps = mutableListOf<File>()
        var theme: ThemeDraft? = null
        // Schon übernommene Teile sind vollständig geprüft: ein späterer Fehler meldet sie statt „keine Karte“
        // (/code-review PR #40), sonst lägen sie unbemerkt und ungewählt im Ordner.
        fun failed(reason: MapImportError): MapImport =
            if (maps.isNotEmpty()) MapImport.OamParts(maps.toList(), skipped = reason) else MapImport.Failed(reason)
        try {
            val zip = ZipInputStream(input)
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!isSafePath(entry.name)) return failed(MapImportError.UNSAFE_ZIP)
                if (entry.isDirectory || isMacMetadata(entry.name)) continue
                val mapName = MapFiles.oamTargetName(entry.name)
                if (mapName != null) {
                    when (val one = writeMap(oamDir, mapName, zip, entry.size, freeSpace)) {
                        is MapImport.OamParts -> maps += one.files
                        // „.map“ ohne Mapsforge-Kopf (Begleitdatei): überspringen, eine echte Karte kann folgen.
                        MapImport.Failed(MapImportError.NO_MAP_IN_ZIP) -> Unit
                        is MapImport.Failed -> return failed(one.reason)
                        else -> Unit
                    }
                } else if (maps.isEmpty() && theme?.overLimit != true) { // nach einer Karte zählt nur noch Karte
                    // Vor der ersten Karte kann ein Eintrag zum Stil oder eine Begleitdatei (.poi) sein: entpacken, bis
                    // eine Stil-Grenze reißt; dann nur noch Karten suchen. „Bombe“ ist es erst, wenn keine Karte folgt.
                    val draft = theme ?: ThemeDraft(themesDir).also { theme = it }
                    draft.add(entry, zip, freeSpace)?.let { return MapImport.Failed(it) }
                }
            }
            if (maps.isNotEmpty()) return MapImport.OamParts(maps)
            return theme?.finish() ?: MapImport.Failed(MapImportError.NO_MAP_IN_ZIP)
        } catch (e: IOException) {
            return failed(failure(e, oamDir, freeSpace))
        } finally {
            theme?.discard()
        }
    }

    /** macOS-Begleiteinträge („__MACOSX/“, „._Name“): keine Karte, auch wenn sie auf .map enden. */
    private fun isMacMetadata(name: String): Boolean =
        name.startsWith("__MACOSX/") || name.substringAfterLast('/').startsWith("._")

    /**
     * Name des ersten Datei-Eintrags der ZIP aus [input] für die Vorschau vor dem Import ([MapImporter.preview]), oder
     * null: kein Eintrag, ZIP kaputt, unzulässiger Pfad oder macOS-Begleiteintrag. Liest nur die ersten [PREVIEW_BYTES];
     * was dahinter liegt (auch Inhalt, den ein „Ordner“-Eintrag mitbringt), liest die Vorschau nie.
     */
    internal fun firstFileName(input: InputStream): String? = try {
        val zip = ZipInputStream(ByteArrayInputStream(input.readNBytes(PREVIEW_BYTES)))
        generateSequence { zip.nextEntry }.firstOrNull { !it.isDirectory }?.name?.takeIf { isSafePath(it) && !isMacMetadata(it) }
    } catch (e: IOException) {
        null
    }

    /** Lose `.map`-Datei (an der Mapsforge-Kennung erkannt) unter [name] übernehmen. */
    fun importMapFile(oamDir: File, name: String?, input: InputStream, freeSpace: (File) -> Long = File::getUsableSpace): MapImport {
        // Ohne brauchbaren Namen eindeutig, sonst ersetzte die nächste namenlose Karte diese (/code-review PR #40).
        val target = MapFiles.oamTargetName(name) ?: freeFallbackName(oamDir)
        return try {
            writeMap(oamDir, target, input, -1, freeSpace)
        } catch (e: IOException) {
            MapImport.Failed(failure(e, oamDir, freeSpace))
        }
    }

    private const val FALLBACK_BASE = "OpenAndroMaps"

    /** „OpenAndroMaps-1.map“, „OpenAndroMaps-2.map“, …: der erste freie Name. */
    private fun freeFallbackName(dir: File): String =
        generateSequence(1) { it + 1 }.map { "$FALLBACK_BASE-$it${MapFiles.OAM_EXTENSION}" }.first { !File(dir, it).exists() }

    /**
     * Eine Karte streamend in eine `.part`-Datei schreiben, Kopf prüfen, dann in einem Schritt umbenennen (ersetzt einen
     * gleichnamigen Teil). [declared] = Größe laut ZIP-Eintrag, -1 = unbekannt.
     */
    private fun writeMap(oamDir: File, name: String, input: InputStream, declared: Long, freeSpace: (File) -> Long): MapImport {
        oamDir.mkdirs()
        if (declared > MAX_MAP_BYTES) return MapImport.Failed(MapImportError.UNSAFE_ZIP)
        if (freeSpace(oamDir) - maxOf(declared, 0) < RESERVE_BYTES) return MapImport.Failed(MapImportError.NO_SPACE)
        val part = File.createTempFile("import-", MapFiles.PART_EXTENSION, oamDir)
        try {
            val limit = if (declared >= 0) declared else MAX_MAP_BYTES
            val error = part.outputStream().use { copyLimited(input, it, limit, oamDir, freeSpace) }
            if (error != null) return MapImport.Failed(error)
            val head = part.inputStream().use { it.readNBytes(MapsforgeHeader.SIZE) }
            if (MapsforgeHeader.readBounds(head) == null) return MapImport.Failed(MapImportError.NO_MAP_IN_ZIP)
            val target = File(oamDir, name)
            if (!part.renameTo(target)) return MapImport.Failed(MapImportError.READ_FAILED)
            return MapImport.OamParts(listOf(target.apply { setLastModified(System.currentTimeMillis()) }))
        } finally {
            part.delete() // nach erfolgreichem Umbenennen gibt es sie nicht mehr
        }
    }

    /**
     * Kopiert höchstens [limit] Bytes; mehr → Größenbombe. Prüft alle [SPACE_CHECK_BYTES] den freien Platz.
     * null = alles kopiert.
     */
    internal fun copyLimited(input: InputStream, out: OutputStream, limit: Long, dir: File, freeSpace: (File) -> Long): MapImportError? {
        val buffer = ByteArray(BUFFER)
        var written = 0L
        var nextCheck = SPACE_CHECK_BYTES
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return null
            written += n
            if (written > limit) return MapImportError.UNSAFE_ZIP
            out.write(buffer, 0, n)
            if (written >= nextCheck) {
                if (freeSpace(dir) < RESERVE_BYTES) return MapImportError.NO_SPACE
                nextCheck += SPACE_CHECK_BYTES
            }
        }
    }

    /**
     * Eintragsname ohne Weg aus dem Zielordner: kein absoluter Pfad, kein „..“-Abschnitt, kein Rückstrich, kein
     * Laufwerksbuchstabe, nicht leer.
     */
    fun isSafePath(name: String): Boolean {
        if (name.isEmpty() || name.startsWith("/") || '\\' in name || ':' in name || '\u0000' in name) return false
        return name.split('/').none { it == ".." }
    }

    /** Lesefehler einordnen: kaputte ZIP, voller Speicher oder Problem des Dateianbieters. */
    private fun failure(e: IOException, dir: File, freeSpace: (File) -> Long): MapImportError = when {
        e is ImportCancelled -> MapImportError.CANCELLED
        // Android 14+ lehnt Einträge mit „..“ schon in getNextEntry ab (ZipException „Invalid zip entry path“).
        e is ZipException && e.message.orEmpty().contains("path", ignoreCase = true) -> MapImportError.UNSAFE_ZIP
        e is ZipException || e is EOFException -> MapImportError.BROKEN_ZIP
        freeSpace(dir) < RESERVE_BYTES -> MapImportError.NO_SPACE // Schreiben scheiterte an vollem Speicher
        else -> MapImportError.READ_FAILED
    }

    /** Stil-Ordner im Entstehen: `import-….part` in [themesDir], erst [finish] macht ihn zum Elevate-Ordner. */
    private class ThemeDraft(private val themesDir: File) {
        private val dir: File = File(themesDir, "import-${System.nanoTime()}${MapFiles.PART_EXTENSION}").apply { mkdirs() }
        private var bytes = 0L
        private var entries = 0
        private var done = false

        /** Eine Stil-Grenze ist gerissen: kein Stil, aber eine folgende Karte zählt noch (Prüfer Teil 2). */
        var overLimit = false
            private set

        /** Eintrag entpacken; Fehler oder null. Der Weg ist schon geprüft, hier zählt nur die Größe ([overLimit]). */
        fun add(entry: ZipEntry, input: InputStream, freeSpace: (File) -> Long): MapImportError? {
            if (++entries > MAX_THEME_ENTRIES) return tooBig()
            val target = File(dir, entry.name)
            // Zweite Sicherung gegen Zip-Slip: das Ziel liegt wirklich im Zwischenordner.
            if (!target.canonicalPath.startsWith(dir.canonicalPath + File.separator)) return MapImportError.UNSAFE_ZIP
            val left = MAX_THEME_BYTES - bytes
            if (entry.size > left) return tooBig()
            if (freeSpace(dir) - maxOf(entry.size, 0) < RESERVE_BYTES) return MapImportError.NO_SPACE
            target.parentFile?.mkdirs()
            val error = target.outputStream().use { OamImporter.copyLimited(input, it, left, themesDir, freeSpace) }
            bytes += target.length()
            return if (error == MapImportError.UNSAFE_ZIP) tooBig() else error
        }

        private fun tooBig(): MapImportError? {
            overLimit = true
            dir.deleteRecursively() // nichts mehr vom Stil behalten, während eine Karte geschrieben wird
            return null
        }

        /** Elevate gefunden: alten Stil ersetzen und den neuen Ordner liefern; ohne Elevate: keine Karte, kein Stil. */
        fun finish(): MapImport {
            if (overLimit) return MapImport.Failed(MapImportError.UNSAFE_ZIP)
            val xml = File(dir, ELEVATE_FILE)
            if (!xml.isFile || !looksLikeRenderTheme(xml)) return MapImport.Failed(MapImportError.NO_MAP_IN_ZIP)
            val target = File(themesDir, ELEVATE_DIR)
            val old = File(themesDir, "old-${System.nanoTime()}${MapFiles.PART_EXTENSION}")
            // Umbenennen gescheitert: Dateisystem, nicht die ZIP (/code-review PR #40) → Lesefehler, nicht „keine Karte“.
            if (target.exists() && !target.renameTo(old)) return MapImport.Failed(MapImportError.READ_FAILED)
            if (!dir.renameTo(target)) {
                old.renameTo(target) // alten Stil zurück
                return MapImport.Failed(MapImportError.READ_FAILED)
            }
            done = true
            old.deleteRecursively()
            return MapImport.Theme(target)
        }

        fun discard() {
            if (!done) dir.deleteRecursively()
        }

        private fun looksLikeRenderTheme(xml: File): Boolean =
            xml.inputStream().use { it.readNBytes(4096) }.toString(Charsets.UTF_8).contains("<rendertheme")
    }
}

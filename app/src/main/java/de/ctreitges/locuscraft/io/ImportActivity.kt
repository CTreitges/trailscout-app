package de.ctreitges.locuscraft.io

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import de.ctreitges.locuscraft.guide.NavigationHub
import de.ctreitges.locuscraft.guide.Speaker
import de.ctreitges.locuscraft.help.HelpController
import de.ctreitges.locuscraft.help.HelpReader
import de.ctreitges.locuscraft.ui.HelpScreen
import de.ctreitges.locuscraft.ui.ScreenOverlay
import de.ctreitges.locuscraft.ui.components.LocalHelp
import de.ctreitges.locuscraft.ui.theme.TrailScoutTheme
import de.ctreitges.locuscraft.ui.components.tsImePadding
import de.ctreitges.locuscraft.ui.theme.enableDarkEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.lifecycleScope
import de.ctreitges.locuscraft.AppIntents
import de.ctreitges.locuscraft.MainActivity
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.diagnostics.CrashLog
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.map.MapImporter
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.ui.ImportActions
import de.ctreitges.locuscraft.ui.ImportScreen
import de.ctreitges.locuscraft.ui.ImportState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Nimmt GPX/KML/KMZ an: „Teilen“ (`ACTION_SEND`, Datei in `EXTRA_STREAM`), „Öffnen mit“ (`ACTION_VIEW`) und die
 * Dateiauswahl der Bibliothek. Liest die Datei ganz, zeigt die Anzahl, übernimmt erst nach Tippen in einer Transaktion.
 * Kartendateien gehen an den Karten-Import — ebenfalls erst nach Tippen (TS-SEC-01): die Activity ist exportiert, den
 * Intent kann auch eine fremde App schicken.
 * Drehen baut den Bildschirm nicht neu auf (configChanges im Manifest); das Übernehmen läuft im Prozess-Scope weiter,
 * auch wenn der Bildschirm geschlossen wird.
 */
class ImportActivity : ComponentActivity() {
    internal var state by mutableStateOf<ImportState>(ImportState.Reading)
        private set
    private val lib by lazy { AppDatabase.get(this).libraryDao() }
    private val help = HelpController(
        HelpReader(lifecycle) { onStatus, onIdle ->
            Speaker(this, onIdle = { runOnUiThread(onIdle) }) { status -> runOnUiThread { onStatus(status) } }
        },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog(this).install()
        help.restoreState(savedInstanceState)
        val restored = savedInstanceState?.let(::restoredState)
        if (restored != null) {
            state = restored // schon übernommen: nicht wieder die Vorschau zeigen (kein Doppel-Import)
        } else {
            val uri = sourceUri(intent)
            lifecycleScope.launch { state = load(uri) }
        }
        enableDarkEdgeToEdge()
        setContent {
            TrailScoutTheme {
                CompositionLocalProvider(LocalHelp provides help) {
                    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
                        Box(if (help.isOpen) Modifier.clearAndSetSemantics {} else Modifier) {
                            val folders by remember { lib.observeFolders() }.collectAsState(initial = emptyList())
                            ImportScreen(
                                state = state,
                                folders = folders.map { it.name },
                                actions = ImportActions(
                                    onImport = ::startImport,
                                    onImportMap = ::confirmMapImport,
                                    onCancel = ::finish,
                                    onShowMap = {
                                        // Vorhandene Karte nach vorn holen statt eine zweite zu öffnen.
                                        startActivity(
                                            Intent(this@ImportActivity, MainActivity::class.java)
                                                .putExtra(AppIntents.EXTRA_SHOW_MAP, true)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                                        )
                                        finish()
                                    },
                                ),
                                modifier = Modifier.padding(padding).tsImePadding(),
                                isHiddenFolder = { Library.isHiddenFolder(it, folders) },
                            )
                        }
                        ImportHelp(help, Modifier.padding(padding))
                    }
                }
            }
        }
    }

    /**
     * „Übernehmen“ in der Karten-Rückfrage: jetzt erst geht die Datei an die Karte, die sie über den Karten-Import
     * übernimmt (Leserecht geht mit). Ohne gezeigte Rückfrage geschieht nichts; auch [MapImporter.import] lehnt eine
     * geteilte Datei ohne diese Bestätigung ab.
     */
    internal fun confirmMapImport() {
        val shown = state as? ImportState.MapPreview ?: return
        val uri = sourceUri(intent) ?: return
        // Der Import liest den Anbieter noch einmal: an den gezeigten Namen und die gezeigte Art binden.
        MapImporter.confirmShared(uri.toString(), shown.fileName, shown.preview.kind)
        startActivity(AppIntents.importMapIntent(this, uri))
        finish()
    }

    /** Kartendatei: Name, Größe und was der Import ersetzen würde — für die Rückfrage, noch ohne etwas zu übernehmen. */
    private fun mapPreview(uri: Uri): ImportState {
        val name = displayName(uri)
        val preview = MapImporter.preview(MapImporter.dirs(this), name) { contentResolver.openInputStream(uri) }
            ?: return ImportState.Failed(GeoError.READ_FAILED)
        return ImportState.MapPreview(name.orEmpty(), sizeBytes(uri), preview)
    }

    private suspend fun load(uri: Uri?): ImportState = withContext(Dispatchers.IO) {
        if (uri == null || !GeoFileReader.isAllowedScheme(uri.scheme)) return@withContext ImportState.Failed(GeoError.READ_FAILED)
        val start = SystemClock.elapsedRealtime()
        val result = GeoFileReader.read { contentResolver.openInputStream(uri) }
        val ms = SystemClock.elapsedRealtime() - start
        when (result) {
            is GeoRead.Ok -> {
                val doc = result.document
                Log.i(TAG, "gelesen in $ms ms: ${result.format}, Tracks ${doc.tracks.size}, Trackpunkte ${doc.tracks.sumOf { it.pointCount }}, Punkte ${doc.waypoints.size}, übersprungen ${doc.skipped}")
                val fileName = displayName(uri)
                ImportState.Preview(doc, result.format, fileName.orEmpty(), suggestedFolder(fileName, doc))
            }
            is GeoRead.Failed -> {
                Log.i(TAG, "nicht übernommen nach $ms ms: ${result.error}")
                if (result.error == GeoError.MAP_FILE) mapPreview(uri) else ImportState.Failed(result.error)
            }
        }
    }

    private fun startImport(folder: String) {
        val preview = state as? ImportState.Preview ?: return
        state = ImportState.Importing
        val now = System.currentTimeMillis()
        val res = applicationContext // Texte auch nach Schließen des Bildschirms (Ressourcen sind threadsicher)
        processScope.launch {
            val start = SystemClock.elapsedRealtime()
            state = try {
                val plan = withContext(Dispatchers.Default) {
                    GeoLibrary.plan(
                        preview.document,
                        folder,
                        now,
                        trackName = { res.getString(R.string.import_track_name, it) },
                        pointName = { res.getString(R.string.import_point_name, it) },
                    )
                }
                val counts = lib.importAll(plan)
                Log.i(TAG, "übernommen in ${SystemClock.elapsedRealtime() - start} ms: $counts")
                ImportState.Done(counts, plan.folderName)
            } catch (e: RuntimeException) { // Speicher voll, Datenbankfehler: Transaktion ist zurückgerollt
                Log.w(TAG, "Übernehmen fehlgeschlagen", e)
                ImportState.SaveFailed
            }
        }
    }

    /**
     * Nach dem Tippen auf „Übernehmen“ zählt nur noch das Ergebnis: Neuaufbau (Schriftgröße, Sprache, Prozessende)
     * zeigt es wieder bzw. meldet die Unterbrechung — nie erneut die Vorschau.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        saveState(state, outState)
        help.saveState(outState)
    }

    /** Vorschlag für den Ordner: Dateiname ohne Endung, sonst Name im Dokument, sonst „Übernommen <Datum>“. */
    private fun suggestedFolder(fileName: String?, doc: GeoDocument): String =
        fileName?.substringBeforeLast('.')?.trim()?.take(GeoLimits.MAX_NAME)?.takeIf { it.isNotEmpty() }
            ?: doc.name?.takeIf { it.isNotBlank() }
            ?: getString(R.string.import_folder_default, LiveFormat.dateTime(System.currentTimeMillis()))

    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: RuntimeException) {
        null
    }

    /** Größe laut Dateianbieter, null wenn er keine nennt (nur für die Anzeige, die Grenzen prüft der Import selbst). */
    private fun sizeBytes(uri: Uri): Long? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    } catch (e: RuntimeException) {
        null
    }

    companion object {
        private const val TAG = "ImportActivity"
        private const val KEY_DONE = "import.done"
        private const val KEY_STARTED = "import.started"

        /** Lebt so lange wie der Prozess: das Übernehmen endet nicht mit dem Bildschirm. */
        private val processScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        /** Nur Ergebnis bzw. „läuft“ sichern; Lesen und Vorschau werden nach dem Neuaufbau einfach wiederholt. */
        fun saveState(state: ImportState, out: Bundle) {
            when (state) {
                is ImportState.Done -> out.putBundle(
                    KEY_DONE,
                    Bundle().apply {
                        putInt("tracks", state.counts.tracks)
                        putInt("trackPoints", state.counts.trackPoints)
                        putInt("points", state.counts.points)
                        putString("folder", state.folder)
                    },
                )
                ImportState.Importing -> out.putBoolean(KEY_STARTED, true)
                else -> Unit
            }
        }

        /** Gesicherter Zustand oder null (= Datei neu lesen). */
        fun restoredState(saved: Bundle): ImportState? {
            saved.getBundle(KEY_DONE)?.let { b ->
                val counts = ImportCounts(b.getInt("tracks"), b.getInt("trackPoints"), b.getInt("points"))
                return ImportState.Done(counts, b.getString("folder").orEmpty())
            }
            return if (saved.getBoolean(KEY_STARTED)) ImportState.Interrupted else null
        }

        /** Datei aus „Teilen“ (EXTRA_STREAM) bzw. „Öffnen mit“ (data). */
        fun sourceUri(intent: Intent): Uri? = when (intent.action) {
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else -> intent.data
        }
    }
}

/** Hilfe über dem Import, mit demselben Stand der Navigation wie in der App: Läuft sie, wird nicht vorgelesen. */
@Composable
internal fun ImportHelp(help: HelpController, modifier: Modifier = Modifier) {
    val navigation by NavigationHub.state.collectAsState()
    if (help.isOpen) ScreenOverlay { HelpScreen(help, navigating = navigation != null, modifier = modifier) }
}

package de.ctreitges.locuscraft

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import de.ctreitges.locuscraft.backup.BackupRunner
import de.ctreitges.locuscraft.backup.RestoreRunner
import de.ctreitges.locuscraft.diagnostics.CrashLog
import de.ctreitges.locuscraft.elevation.files.ElevationData
import de.ctreitges.locuscraft.guide.GuidanceStarter
import de.ctreitges.locuscraft.guide.Speaker
import de.ctreitges.locuscraft.help.HelpController
import de.ctreitges.locuscraft.help.HelpReader
import de.ctreitges.locuscraft.io.ImportActivity
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.map.MapCamera
import de.ctreitges.locuscraft.map.MapEngine
import de.ctreitges.locuscraft.map.MapKind
import de.ctreitges.locuscraft.map.MapManager
import de.ctreitges.locuscraft.map.MapOverlays
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.map.MapTap
import de.ctreitges.locuscraft.map.MapTapListener
import de.ctreitges.locuscraft.map.MapZoom
import de.ctreitges.locuscraft.map.maplibre.MapLibreEngine
import de.ctreitges.locuscraft.map.mapsforge.MapsforgeEngine
import de.ctreitges.locuscraft.recording.AliveMarkFile
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.recording.RecordingHub
import de.ctreitges.locuscraft.recording.RecordingService
import de.ctreitges.locuscraft.recording.applyWithoutForeground
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.offline.NearbyReader
import de.ctreitges.locuscraft.search.PhotonClient
import de.ctreitges.locuscraft.settings.AppSettings
import de.ctreitges.locuscraft.settings.SettingsStore
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.ProfilePoint
import de.ctreitges.locuscraft.ui.CompassController
import de.ctreitges.locuscraft.ui.CoordinatesController
import de.ctreitges.locuscraft.ui.FinishedRecordingController
import de.ctreitges.locuscraft.ui.FirstRunController
import de.ctreitges.locuscraft.ui.FirstRunPurpose
import de.ctreitges.locuscraft.ui.LibraryController
import de.ctreitges.locuscraft.ui.LocalAppSettings
import de.ctreitges.locuscraft.ui.KeptMessages
import de.ctreitges.locuscraft.ui.MapMessages
import de.ctreitges.locuscraft.ui.MeasureController
import de.ctreitges.locuscraft.ui.MapPointController
import de.ctreitges.locuscraft.ui.NoticeAction
import de.ctreitges.locuscraft.ui.PlacingMap
import de.ctreitges.locuscraft.ui.PlannerController
import de.ctreitges.locuscraft.ui.RoundTripController
import de.ctreitges.locuscraft.ui.WorkSwitch
import de.ctreitges.locuscraft.ui.RideController
import de.ctreitges.locuscraft.ui.RoomFinishedRecordings
import de.ctreitges.locuscraft.ui.NearbyController
import de.ctreitges.locuscraft.ui.ParkingController
import de.ctreitges.locuscraft.ui.RouteFromHere
import de.ctreitges.locuscraft.ui.SearchController
import de.ctreitges.locuscraft.ui.StartHint
import de.ctreitges.locuscraft.ui.UnseenFinish
import de.ctreitges.locuscraft.ui.VoiceTestController
import de.ctreitges.locuscraft.ui.mapCovers
import de.ctreitges.locuscraft.ui.MapCovers
import de.ctreitges.locuscraft.ui.Screen
import de.ctreitges.locuscraft.ui.settings.SettingsPage
import de.ctreitges.locuscraft.ui.WeatherController
import de.ctreitges.locuscraft.ui.WeatherSpot
import de.ctreitges.locuscraft.ui.shareLocationIntent
import de.ctreitges.locuscraft.ui.theme.TrailScoutTheme
import de.ctreitges.locuscraft.ui.theme.enableDarkEdgeToEdge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Kartenbildschirm: Lebenszyklus der Karte und Verdrahtung der Teile. Die Bildschirme stehen in [MainScreen] und
 * [MainOverlays], Standort in [LocationController], Kamera in [MapCamera], Navigationsstart in [GuidanceStarter],
 * Einstiege von außen in [AppIntents] (Todo 01a23197-02b7). Die Karte selbst zeichnet der Kartenmotor hinter
 * [MapEngine]; nur hier wird entschieden, welcher es ist: MapLibre für PMTiles, Mapsforge für OpenAndroMaps. Wechselt
 * die Kartenart, baut sich die Activity neu auf (wie beim Drehen: Zustand von Planer, Bibliothek, Folgen und Drehmodus
 * bleibt) und übergibt Mitte, Zoom und Drehung an den neuen Motor ([MapCamera.open]).
 */
class MainActivity : ComponentActivity() {
    internal lateinit var mapEngine: MapEngine
    internal lateinit var location: LocationController
    internal lateinit var camera: MapCamera

    /** Für den Maßstab; 0 = noch keine Karte. */
    internal var metersPerPixel by mutableDoubleStateOf(0.0)
    internal lateinit var maps: MapManager
    internal val dao by lazy { AppDatabase.get(this).trackDao() }
    internal val lib by lazy { AppDatabase.get(this).libraryDao() }
    internal var showProfileDialog by mutableStateOf(false)

    private val kept by lazy { KeptMessages.of(this) }

    /** Alle Meldungen auf der Karte (map-screen.md §2.6); sie überstehen den Neuaufbau. */
    internal val messages: MapMessages get() = kept.messages
    internal lateinit var library: LibraryController

    /** Nach „Stopp“ sofort speichern und das Feld dazu auf der Karte. */
    internal lateinit var finished: FinishedRecordingController
    internal lateinit var routing: RoutingData
    internal lateinit var elevation: ElevationData

    /** Seite, mit der die Einstellungen als Nächstes aufgehen; null = Übersicht. */
    internal var settingsPage: SettingsPage? = null

    // Context7: Activity Result API — registerForActivityResult an der Activity: Das Ergebnis kommt auch an, wenn sie beim
    // Drehen neu entsteht, während die Dateiauswahl offen ist.
    private val pickMap = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            maps.import(uri)
            openMapSettings() // aus den Einstellungen heraus ist die Seite schon offen
        }
    }
    internal lateinit var planner: PlannerController
    internal lateinit var round: RoundTripController
    internal lateinit var measure: MeasureController
    internal lateinit var works: WorkSwitch
    /** „Dein Standort ist nicht aktuell …“ für jede Route, die am Standort beginnt. */
    internal val startHint by lazy { StartHint(resources, location::lastFix, location::lastFixNanos, ::positionIsOld, kept.startNotes, messages::sayStart) }
    internal lateinit var routeFromHere: RouteFromHere
    internal val coords = CoordinatesController(onMarked = { mapPoint.close() })
    internal val mapPoint = MapPointController(mapUnderCross(), onClosed = { library.mover.crossClosed(it) }, onPlace = { library.onPlaced(it) })

    /** Klappt den offenen Bereich der Leiste zu; null, solange nichts aufgeklappt ist. */
    internal var closePanel: (() -> Unit)? = null
    internal lateinit var search: SearchController
    internal lateinit var nearby: NearbyController
    internal val weather by lazy { WeatherController.get(this) }
    internal lateinit var guidance: GuidanceStarter
    internal lateinit var firstRun: FirstRunController
    internal val crashLog by lazy { CrashLog(this) }

    /** Offener Absturzbericht (Text), aus dem Hinweis nach dem Start oder aus den Einstellungen. */
    internal var crashReport by mutableStateOf<String?>(null)
    internal val backup by lazy { BackupRunner.get(this) }
    internal val compass = CompassController()
    internal val ride = RideController()

    /** Hilfeseiten mit Vorlesen über die Stimme der Navigation (Rückmeldungen auf dem UI-Thread). */
    internal val help = HelpController(
        HelpReader(lifecycle) { onStatus, onIdle ->
            Speaker(this, onIdle = { runOnUiThread(onIdle) }) { status -> runOnUiThread { onStatus(status) } }
        },
    )

    internal val parking: ParkingController by lazy { newParking() }

    /** Bildschirme, die die Karte verdecken; [MapCovers.showMap] schließt sie für „Zur Karte“. */
    internal val covers by lazy { mapCovers(library, planner, coords, search, nearby, compass, ride, help, weather, parking) }

    /** Zwischen onStart und onStop: nur dann misst der Kompass-Bildschirm (Sensor, Position). */
    internal var appVisible by mutableStateOf(false)

    /** Einstellungen des Nutzers (M3b Teil 3), beim Start gelesen, bei jeder Änderung sofort gespeichert. */
    internal var settings by mutableStateOf(AppSettings())

    /** Test-Ansage in den Einstellungen mit derselben Stimme wie die Navigation (Rückmeldung auf dem UI-Thread). */
    internal val voiceTest = VoiceTestController { onStatus -> Speaker(this) { status -> runOnUiThread { onStatus(status) } } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        crashLog.install()
        // Kartenart zuerst: sie bestimmt den Motor (Rückrufe kommen erst nach onCreate).
        // Einstellungen und Höhendaten davor: Sie bestimmen das Aussehen der OpenAndroMaps-Karte.
        settings = SettingsStore.load(this)
        elevation = ElevationData.get(this).apply { load() }
        maps = MapManager(
            this, MapManager.processScope, onShowMap = ::showMap, onNoMap = ::switchEngine,
            look = { settings.mapLook(elevation.dir, elevation.loaded) },
            onRedraw = { if (it.kind == mapEngine.kind) camera.showMap(it, moveCamera = false) else switchEngine() },
        ) { messages.say(it) }
        val startMap = maps.load()
        val kind = startMap?.kind ?: MapKind.PMTILES
        mapEngine = when (kind) {
            MapKind.PMTILES -> MapLibreEngine(
                activity = this,
                savedInstanceState = savedInstanceState,
                iconSizePx = (POINT_ICON_DP * resources.displayMetrics.density).toInt(),
                plannerHitPx = PLANNER_HIT_DP * resources.displayMetrics.density,
            )
            MapKind.MAPSFORGE -> MapsforgeEngine(
                activity = this,
                iconSizePx = (POINT_ICON_DP * resources.displayMetrics.density).toInt(),
                plannerHitPx = PLANNER_HIT_DP * resources.displayMetrics.density,
                onStyleFailed = { messages.say(getString(MapsforgeEngine.styleErrorText(it))) },
            )
        }
        library = LibraryController(
            this, lifecycleScope, lib,
            quickUndo = kept.quickUndo,
            onUndoable = messages::say,
            onShowPoint = ::showPointOnMap,
            onMovePoint = {
                covers.showMap()
                mapPoint.openAt(it)
            },
            onMoveEnd = mapPoint::close,
            onMessage = { messages.say(it) },
            mapImage = { region -> maps.active?.takeIf { it.kind == mapEngine.kind }?.let { mapEngine.image(it, region) } },
        )
        library.restoreState(savedInstanceState)
        MapOverlays(mapEngine.layers).sync(lifecycleScope, lib, library.selected.id)
        finished = FinishedRecordingController(
            lifecycleScope,
            RoomFinishedRecordings(dao, lib, getString(R.string.save_folder_default)),
            onContinue = { RecordingService.send(this, RecordingService.ACTION_RESUME) },
            // „Stopp“ aus der Benachrichtigung: Das Feld sieht erst, wer die App öffnet, darum hier eine kurze Meldung.
            onSaved = {
                RecordingHub.clear() // Meldung zu einem vorher gescheiterten Befehl ist erledigt (Prüfer TF-REC)
                if (!appVisible) Toast.makeText(this, R.string.form_recording_saved, Toast.LENGTH_LONG).show()
            },
            canRecord = { checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED },
            unseen = UnseenFinish(getSharedPreferences(UnseenFinish.PREFS, MODE_PRIVATE)),
            visible = { appVisible },
        )
        finished.restoreState(savedInstanceState)
        finished.start()
        RestoreRunner.get(this).removeLeftovers()
        library.sweepPhotos() // verwaiste Fotos (App beim offenen Punkt weggewischt) aufräumen
        listenForPointTaps()
        location = LocationController(this, mapEngine, savedInstanceState, crossStands = { mapPoint.active }) { camera.bounds }
        camera = MapCamera(this, mapEngine, location)
        mapEngine.onMetersPerPixelChanged { metersPerPixel = it }
        startMap?.let { camera.open(it, savedInstanceState) }
        routing = RoutingData.get(this).apply { load() }
        planner = PlannerController(this, lifecycleScope, routing, lib::saveRoute, mapEngine.layers::showPlan, library::share) { messages.say(it) }
        planner.restoreState(savedInstanceState)
        round = RoundTripController(this, lifecycleScope, planner, routing, location::lastPosition, startHint, mapEngine.layers::showPlan)
        round.restoreState(savedInstanceState)
        measure = MeasureController(mapEngine.layers::showPlan)
        measure.restoreState(savedInstanceState)
        works = WorkSwitch(planner, round, measure, mapPoint, coords)
        routeFromHere = RouteFromHere(planner, works, startHint)
        guidance = GuidanceStarter(
            this, location, lib::trackPoints,
            onMessage = { messages.say(it) },
            askPermissions = { firstRun.steps.start(FirstRunPurpose.GUIDE) },
            onNeedsSettings = { messages.say(it, action = NoticeAction.APP_SETTINGS) },
            onWhileGuided = { messages.say(it, whileGuided = true) },
        ) {
            planner.suspendForNavigation()
            coords.startNavigation()
            mapPoint.close()
        }
        firstRun = FirstRunController(this, location, onReady = ::permissionsReady, onRefused = ::permissionsRefused)
        firstRun.steps.restoreState(savedInstanceState)
        showProfileDialog = savedInstanceState?.getBoolean(KEY_PROFILE) ?: false
        coords.restoreState(savedInstanceState)
        mapPoint.restoreState(savedInstanceState)
        // Ortssuche: der Client bekommt nur den Suchtext (Bedrohungsmodell R9), Netz nur im Hintergrund; der Netzstatus
        // entscheidet nur die Meldung bei einem Fehler (TS-INTERNET).
        val photon = PhotonClient("${AppInfo.NAME}/${BuildConfig.VERSION_NAME}")
        search = SearchController(lifecycleScope, photon::search, online = { NetworkState.isOnline(this) }, places = mapPlaces())
        search.restoreState(savedInstanceState)
        nearby = NearbyController(
            lifecycleScope, NearbyReader()::read, ::mapFiles, here = location::lastPosition,
            isOld = { location.lastPosition() != null && positionIsOld(location.lastFixNanos()) },
        )
        nearby.restoreState(savedInstanceState)
        weather.restoreState(savedInstanceState)
        compass.restoreState(savedInstanceState)
        ride.restoreState(savedInstanceState)
        help.restoreState(savedInstanceState)
        parking.restoreState(savedInstanceState)
        backup.restoreState(savedInstanceState)
        parking.start()
        if (savedInstanceState == null) {
            importSharedMap(intent)
            loadPlanFromIntent(intent)
        }
        enableDarkEdgeToEdge()
        setContent {
            // Einstellungen für alle Bildschirme (Koordinatenformat, Navigation); ändern sie sich, zeichnet alles neu.
            TrailScoutTheme {
                CompositionLocalProvider(LocalAppSettings provides settings) {
                    // Auch der Kamera-Ausschnitt zählt: Im Querformat liegt er seitlich, außerhalb der Systemleisten.
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
                    ) { padding -> MainScreen(padding) }
                }
            }
        }
    }

    /** Ist die Position von [fixNanos] jetzt alt? Heißt beim Wetter, bei „In der Nähe“ und am Start einer Route dasselbe. */
    private fun positionIsOld(fixNanos: Long?) = WeatherSpot.isOld(
        fixNanos?.let { (SystemClock.elapsedRealtimeNanos() - it) / 1_000_000 },
        approximate = location.access == LocationAccess.APPROXIMATE,
    )

    private fun permissionsReady(purpose: FirstRunPurpose) {
        when (purpose) {
            FirstRunPurpose.RECORD -> showProfileDialog = true
            FirstRunPurpose.GUIDE -> {
                // „Ohne Abbiege-Ansagen …“ steht schon da und bleibt neben dem Hinweis stehen.
                if (guidance.onPermission()) showNotificationHint(keepStanding = true)
            }
        }
    }

    private fun permissionsRefused(purpose: FirstRunPurpose) {
        // „Ungefähr“ erlaubt und Android fragt nicht mehr nach: Nur die Einstellungen helfen noch.
        val settingsOnly = location.access == LocationAccess.APPROXIMATE &&
            !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
        if (settingsOnly) location.openAppSettings()
        when {
            purpose == FirstRunPurpose.GUIDE -> guidance.onPermission()
            location.access == LocationAccess.APPROXIMATE -> messages.recordNeedsPrecise = true
            else -> location.onDenied()
        }
    }

    /** Benachrichtigung gerade abgelehnt: einmal sagen, was damit fehlt (V14). */
    internal fun showNotificationHint(keepStanding: Boolean = false) {
        if (firstRun.steps.takeHint()) messages.say(getString(R.string.first_notify_refused), keepStanding = keepStanding)
    }

    /** Karte aus der Kartenverwaltung zeigen; andere Kartenart = anderer Motor, also Neuaufbau. */
    private fun showMap(source: MapSource) {
        if (source.kind == mapEngine.kind) camera.showMap(source, moveCamera = true) else switchEngine()
    }

    /** Kartenmotor wechseln: Neuaufbau; „Karte gewechselt: …“ übersteht ihn wie jede Meldung ([KeptMessages]). */
    private fun switchEngine() = recreate()

    internal fun changeSettings(new: AppSettings) {
        settings = new
        SettingsStore.save(this, new)
        maps.applyLook() // zeichnet nur neu, wenn sich das Aussehen der Karte geändert hat
    }

    /** Die Karte für das Fadenkreuz ([MapPointController]). */
    private fun mapUnderCross() = object : PlacingMap {
        // Vor dem Laden steht MapLibre auf 0°/0°.
        override fun center() = if (camera.loaded) mapEngine.position()?.center else null
        override fun zoom() = mapEngine.position()?.zoom
        override fun metersPerPixel() = metersPerPixel
        override fun widthPx() = mapEngine.view.width
        override fun glideTo(point: GeoPoint, closer: Boolean) {
            val now = zoom() ?: MapCamera.JUMP_ZOOM
            camera.jumpTo(point, if (closer) maxOf(now, MapCamera.JUMP_ZOOM) else now)
        }
        override fun stopFollowing() = location.stopFollowing()
        override fun buzz() {
            mapEngine.view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    /**
     * Langes Tippen auf die Karte stellt das Fadenkreuz an diese Stelle (nicht beim Planen); Tippen auf einen Punkt öffnet ihn zum Bearbeiten. Ist der
     * Routenplaner offen, gehört das kurze Tippen ihm: Planerpunkt wählen bzw. Punkt setzen/verschieben.
     */
    private fun listenForPointTaps() {
        mapEngine.setTapListener(object : MapTapListener {
            override fun onLongPress(point: GeoPoint) {
                mapPoint.longPress(point, planning = works.active)
            }

            override fun onTap(tap: MapTap): Boolean {
                if (mapPoint.tapMap(closePanel)) return true
                if (planner.active && coords.target == null) {
                    planner.tapMap(tap.point, tap.plannerPointIndex(), closePanel)
                    return true
                }
                if (measure.active && coords.target == null) {
                    measure.tapMap(tap.point, closePanel)
                    return true
                }
                if (round.active && coords.target == null) {
                    round.tapMap(tap.point, closePanel)
                    return true
                }
                return library.tapMap(tap.pointId())
            }
        })
    }

    /** Gewählte Datei an den Import-Bildschirm geben (derselbe Weg wie „Öffnen mit“). */
    internal fun openImport(uri: Uri) {
        startActivity(
            Intent(this, ImportActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    /** Stelle eines Punkts zeigen, gleich, welcher Bildschirm gerade über der Karte liegt. */
    private fun showPointOnMap(spot: GeoPoint) {
        covers.showMap()
        camera.jumpTo(spot, MapCamera.POINT_ZOOM)
    }

    /** Track (und seinen Ordner) sichtbar machen und auf der Karte ganz ins Bild holen. */
    internal fun showTrackOnMap(track: TrackEntity) {
        lifecycleScope.launch {
            lib.showTrack(track.id)
            camera.showAll(lib.trackPoints(track.id).map { GeoPoint(it.lat, it.lon) }, closest = MapZoom.MAX)
        }
    }

    /**
     * Angetippte Stelle des Höhenprofils: Track sichtbar machen, Stelle markieren (wie ein Suchtreffer, mit Weg ab Start
     * und Höhe als Beschriftung) und dorthin gleiten. Die Leiste schließt „Zurück“ wie beim Suchtreffer.
     */
    internal fun showSpotOnMap(track: TrackEntity, spot: ProfilePoint) {
        lifecycleScope.launch {
            lib.showTrack(track.id)
            coords.showFound(spot.position, getString(R.string.elevation_spot, LiveFormat.distance(spot.distanceM), spot.altitudeM.roundToInt()))
            camera.jumpTo(spot.position)
        }
    }

    /**
     * „Karte hinzufügen“ in „Karte wählen“ und in den Einstellungen: Dateiauswahl, danach „Karten und Daten“ mit dem
     * Fortschritt. Läuft schon eine Übernahme, gleich dorthin: Eine zweite nähme [MapManager.import] nicht an.
     */
    internal fun addMap() {
        if (maps.importing) openMapSettings() else pickMap.launch(arrayOf("*/*"))
    }

    /** „Karten und Daten“ öffnen, nicht die Übersicht der Einstellungen. */
    internal fun openMapSettings() {
        settingsPage = SettingsPage.MAPS
        library.screen = Screen.SETTINGS
    }

    /**
     * „Karten holen“: Downloadseite von OpenAndroMaps im Browser (Seite statt Direkt-Download, OAM
     * verbietet Direktlinks). Die geladene ZIP kommt über „Karte hinzufügen“ oder „Öffnen mit“ zurück. False = kein Browser da,
     * die Meldung steht auf der Karte.
     */
    internal fun openMapsPage(): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MapSource.OAM_PAGE)).addCategory(Intent.CATEGORY_BROWSABLE))
        true
    } catch (e: ActivityNotFoundException) {
        messages.say(getString(R.string.maps_get_no_browser))
        false
    }

    /** „Teilen …“ auf „Mein Standort“: Android-Auswahl mit dem Text (ohne passende App meldet die Auswahl das selbst). */
    internal fun shareLocation(fix: LocationFix) {
        startActivity(shareLocationIntent(this, fix, settings.coordinates))
    }

    /** „Zur Karte“ nach einem Import holt diese Instanz nach vorn (keine zweite Karte) und zeigt die Karte. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(AppIntents.EXTRA_SHOW_MAP, false)) {
            covers.showMap() // auch Suche, Hilfe, Kompass …; offene Formulare bleiben
        }
        importSharedMap(intent)
        loadPlanFromIntent(intent)
    }

    /** Plan aus [AppIntents.planIntent] (Debug-Einstieg für den Mengentest) übernehmen. */
    private fun loadPlanFromIntent(intent: Intent) {
        val (points, profile) = AppIntents.planFrom(intent) ?: return
        library.showMap()
        works.toPlanner { planner.load(points, profile) }
    }

    /** Geteilte Kartendatei (vom Import-Bildschirm weitergereicht): wie „Karte hinzufügen“, nur `content://`. */
    private fun importSharedMap(intent: Intent) {
        val uri = AppIntents.sharedMapUri(intent) ?: return
        covers.showMap()
        if (maps.importing) {
            messages.say(getString(R.string.map_import_busy))
            return
        }
        maps.import(uri, shared = true)
    }

    override fun onStart() {
        super.onStart()
        mapEngine.onStart()
        location.setStarted(true)
        appVisible = true
        finished.onSeen()
        resumeRecordingService()
    }

    /**
     * Läuft laut Datenbank eine Aufzeichnung, den Dienst (wieder) anstoßen — etwa wenn Android ihn nach einem
     * Prozessende nicht aus dem Hintergrund neu starten durfte. Nur aus der sichtbaren App erlaubt. Ohne genauen
     * Standort (entzogen oder auf „ungefähr“ gestellt) die Aufzeichnung anhalten, damit die Zeit nicht weiterzählt;
     * das Aufzeichnungsfeld nennt den Grund.
     */
    internal fun resumeRecordingService() {
        val precise = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        lifecycleScope.launch {
            try {
                if (!precise) {
                    val mark = AliveMarkFile.of(this@MainActivity).read()
                    dao.applyWithoutForeground(RecordingService.ACTION_RESTORE, System.currentTimeMillis(), mark)
                    return@launch
                }
                val state = dao.activeTrack()?.state
                if (state != TrackState.RECORDING && state != TrackState.PAUSED) return@launch
                // Die DB-Abfrage kann länger dauern als die App sichtbar ist; aus dem Hintergrund wirft der Start.
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
                RecordingService.send(this@MainActivity, RecordingService.ACTION_RESTORE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // ForegroundServiceStartNotAllowedException oder Datenbankfehler
                Log.w(TAG, "Aufzeichnung nicht fortgesetzt", e)
                RecordingHub.resumeFailed(AliveMarkFile.of(this@MainActivity).read())
            }
        }
    }

    /** „Speicher ansehen“: Speicherübersicht von Android, dort lässt sich Platz schaffen. */
    internal fun openStorageSettings() {
        try {
            startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    override fun onResume() {
        super.onResume()
        mapEngine.onResume()
        refreshAccess()
    }

    /** Erlaubnis neu lesen. Die erste schaltet Folgen selbst ein, außer das Fadenkreuz steht (entscheidet [LocationController]). */
    internal fun refreshAccess() = location.refreshAccess()

    override fun onPause() {
        super.onPause()
        mapEngine.onPause()
    }

    override fun onStop() {
        super.onStop()
        location.setStarted(false)
        appVisible = false
        camera.saveView()
        mapEngine.onStop()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        mapEngine.onLowMemory()
    }

    override fun onDestroy() {
        super.onDestroy()
        voiceTest.stop()
        help.reader.stop()
        maps.detach()
        guidance.cancelPreparing()
        round.stop()
        planner.stop() // Berechnung nicht weiterlaufen lassen; nach dem Drehen rechnet restoreState neu
        mapEngine.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapEngine.onSaveInstanceState(outState)
        camera.saveState(outState, crosshair = if (mapPoint.active) mapPoint.spotNow() else null)
        location.saveState(outState)
        firstRun.steps.saveState(outState)
        outState.putBoolean(KEY_PROFILE, showProfileDialog)
        library.saveState(outState)
        finished.saveState(outState)
        planner.saveState(outState)
        round.saveState(outState)
        measure.saveState(outState)
        coords.saveState(outState)
        mapPoint.saveState(outState)
        search.saveState(outState)
        nearby.saveState(outState)
        weather.saveState(outState)
        compass.saveState(outState)
        ride.saveState(outState)
        help.saveState(outState)
        parking.saveState(outState)
    }

    companion object {
        private const val TAG = "MainActivity"
        private const val KEY_PROFILE = "record.profile"
        const val LIVE_TICK_MS = 1_000L
        const val PLANNER_HIT_DP = 24 // Planerpunkt antippen: großzügiger Bereich um den Kreis (14 dp)
        const val POINT_ICON_DP = 40
    }
}

package de.ctreitges.locuscraft.location

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.map.MapBounds
import de.ctreitges.locuscraft.map.MapEngine
import de.ctreitges.locuscraft.map.MapRotation
import de.ctreitges.locuscraft.map.MapSwitch
import de.ctreitges.locuscraft.map.NeedleState
import de.ctreitges.locuscraft.map.RotationMode
import de.ctreitges.locuscraft.map.StartFollow
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.delay

/**
 * Standort für den Kartenbildschirm: Erlaubnis, Hinweis-Banner, Folgen, Drehmodus und Alter der letzten Position.
 * Aus MainActivity herausgelöst (Todo 01a23197-02b7). [mapBounds] liefert das Gebiet der gezeigten Karte für das erste
 * Folgen nach dem Start ([MapSwitch.startFollow], Todo 01a23189-9c40). Steht das Fadenkreuz ([crossStands]), fällt dieses
 * erste Folgen aus: Es zöge die Karte unter dem Kreuz weg, auch wenn sie beim Erlauben noch lädt.
 */
// Context7: Android „Request location permissions“ (developer.android.com/develop/sensors-and-location/location/permissions/runtime) —
// RequestMultiplePermissions mit FINE+COARSE, Nutzer kann „ungefähr“ wählen; im Zusammenhang fragen.
class LocationController(
    private val activity: ComponentActivity,
    private val map: MapEngine,
    savedInstanceState: Bundle?,
    private val crossStands: () -> Boolean = { false },
    private val mapBounds: () -> MapBounds?,
) {
    var access by mutableStateOf(LocationAccess.NONE)
        private set

    /** Standort am Handy eingeschaltet (Schalter in den Schnelleinstellungen, unabhängig von der Erlaubnis). */
    var locationOn by mutableStateOf(true)
        private set
    private var askedBefore by mutableStateOf(prefs().getBoolean(PREF_ASKED, false))
    var bannerDismissed by mutableStateOf(savedInstanceState?.getBoolean(KEY_BANNER_DISMISSED) ?: false)
    var following by mutableStateOf(false)
        private set
    var rotation by mutableStateOf(
        MapRotation.restore(savedInstanceState?.getString(KEY_ROTATION), prefs().getString(PREF_ROTATION, null)),
    )
        private set
    var mapBearing by mutableFloatStateOf(0f)
        private set

    /** Gerät mit GPS-Empfänger; ohne ihn melden sich beide Kartenmotoren nicht für den GPS-Kurs an. */
    private val hasGps = LocationManager.GPS_PROVIDER in activity.getSystemService(LocationManager::class.java).allProviders

    /** Was die Kompassnadel zeigt. Kurs gibt es wie in den Kartenmotoren nur mit genauer Erlaubnis und GPS-Empfänger. */
    val needle: NeedleState get() = MapRotation.needle(rotation, following, courseFeed = access == LocationAccess.PRECISE && hasGps)
    var fix by mutableStateOf(FixState.NONE)
        private set
    val mapLocation: MapLocation = map.location.also { on -> on.connect(rotation, ::rotationChanged) { following = it } }

    /** Ersatz für [mapLocation], solange keine Karte geladen ist. */
    private val deviceLocation = DeviceLocation(activity)
    private var started = false

    /** Letzte Position, auch ohne Karte: [lastPosition] fürs Rechnen, [lastFix] mit Genauigkeit, [lastLocation] mit allem. */
    fun lastPosition(): GeoPoint? = mapLocation.lastPosition() ?: deviceLocation.last?.let { GeoPoint(it.latitude, it.longitude) }

    fun lastFix(): LocationFix? = mapLocation.lastFix() ?: deviceLocation.fix

    fun lastLocation(): Location? = mapLocation.lastLocation() ?: deviceLocation.last

    fun lastFixNanos(): Long? = mapLocation.lastFixNanos() ?: deviceLocation.last?.elapsedRealtimeNanos

    /** Nach dem Drehen: wieder folgen nur, wenn die Karte vorher gefolgt ist; die Kamera stellt die Kartenansicht selbst her. */
    private var followOnFirstEnable = savedInstanceState?.getBoolean(KEY_FOLLOWING) ?: true

    /** Vor dem Drehen folgte die Karte schon, nicht nur der Wunsch stand noch offen: Dann folgt sie auch mit Fadenkreuz weiter. */
    private val followedBefore = savedInstanceState?.getBoolean(KEY_FOLLOWED) ?: false

    /** Erstes Folgen wartet auf die erste Position ([StartFollow.WAIT]); jede eigene Kamerabewegung bricht es ab. */
    var waitingForStartFix by mutableStateOf(false)
        private set

    /** Schon einmal abgelehnt: Android zeigt dann oft keinen Dialog mehr, nur [openAppSettings] hilft sicher. */
    val denied: Boolean get() = access == LocationAccess.NONE && askedBefore

    val banner: LocationBanner get() = LocationState.banner(access, askedBefore, bannerDismissed, locationOn)

    init {
        map.onBearingChanged { mapBearing = it }
        // Verschiebt, zoomt oder dreht der Nutzer die Karte, bevor die erste Position da ist, zieht diese sie nicht
        // mehr weg (Review PR #31: auch Zoomen und Drehen).
        map.onUserGesture { waitingForStartFix = false }
        refreshAccess()
    }

    /** Erlaubnis neu lesen (Start, Rückkehr aus den Einstellungen) und den Pfeil passend ein- oder ausschalten. */
    fun refreshAccess() {
        access = LocationState.access(
            fine = granted(Manifest.permission.ACCESS_FINE_LOCATION),
            coarse = granted(Manifest.permission.ACCESS_COARSE_LOCATION),
        )
        refreshLocationOn()
        syncLocation()
    }

    /** Wieder eingeschaltet: Der nächste Ausfall zeigt den Hinweis erneut, auch wenn dieser geschlossen wurde. */
    private fun refreshLocationOn() {
        val on = activity.getSystemService(LocationManager::class.java).isLocationEnabled
        if (on && !locationOn) bannerDismissed = false
        locationOn = on
    }

    /** Abgelehnt oder Dialog geschlossen: Hinweis mit Weg zu den Einstellungen (wieder) zeigen und das Fragen merken. */
    fun onDenied() {
        askedBefore = true
        prefs().edit().putBoolean(PREF_ASKED, true).apply()
        bannerDismissed = false
    }

    /** Nach jedem Laden eines Kartenstils und nach Änderung der Erlaubnis. */
    fun syncLocation() {
        syncDeviceLocation()
        if (!mapLocation.isAttached) return
        val enabled = access != LocationAccess.NONE
        mapLocation.setEnabled(enabled, LocationState.staleAfterMs(access))
        if (!enabled) following = false
        if (enabled && followOnFirstEnable) {
            followOnFirstEnable = false
            if (followedBefore || !crossStands()) {
                waitingForStartFix = true
                followOnStart()
            }
        }
    }

    /** App sichtbar (onStart) bzw. nicht mehr (onStop). */
    fun setStarted(started: Boolean) {
        this.started = started
        mapLocation.setStarted(started)
        syncDeviceLocation()
    }

    private fun syncDeviceLocation() = deviceLocation.setRunning(started && access != LocationAccess.NONE && !mapLocation.isAttached)

    /**
     * Erstes Folgen nach dem Start: nur mit Standort im Kartengebiet, sonst bleibt die Ansicht auf der Karte (vorher zog
     * sie ins Graue). Ohne Position prüft [watchFix] erneut, sobald eine da ist.
     */
    private fun followOnStart() {
        // Nur eine frische Position entscheidet: eine alte gespeicherte (gestern woanders) hielte die Karte sonst für
        // immer vom Folgen ab, obwohl Sekunden später die echte im Kartengebiet kommt (Review PR #31).
        val fresh = LocationState.fix(mapLocation.lastFixNanos(), SystemClock.elapsedRealtimeNanos(), LocationState.staleAfterMs(access))
        val position = mapLocation.lastPosition().takeIf { fresh == FixState.FRESH }
        when (MapSwitch.startFollow(mapBounds(), position)) {
            StartFollow.WAIT -> return
            StartFollow.FOLLOW -> follow()
            StartFollow.STAY -> waitingForStartFix = false
        }
    }

    /** Alter der letzten Position laufend prüfen: steuert „Suche GPS-Signal …“ und das wartende erste Folgen. */
    suspend fun watchFix() {
        while (true) {
            fix = LocationState.fix(lastFixNanos(), SystemClock.elapsedRealtimeNanos(), LocationState.staleAfterMs(access))
            refreshLocationOn()
            if (waitingForStartFix) followOnStart()
            delay(FIX_CHECK_MS)
        }
    }

    fun follow() {
        waitingForStartFix = false
        mapLocation.follow()
    }

    /** Folgen beenden, bevor die App die Kamera woandershin bewegt (Track, Suchtreffer, Kartengebiet). */
    fun stopFollowing() {
        waitingForStartFix = false
        mapLocation.stopFollowing()
    }

    fun chooseRotation(mode: RotationMode) {
        waitingForStartFix = false
        mapLocation.setRotation(mode)
    }

    /** Modus merken (übersteht Neustart); frei gedreht wird nicht gespeichert, der Start ist dann wieder der alte Modus. */
    private fun rotationChanged(mode: RotationMode) {
        rotation = mode
        if (mode != RotationMode.FREE) prefs().edit().putString(PREF_ROTATION, mode.name).apply()
    }

    fun openAppSettings() {
        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
    }

    /** Der Schalter „Standort verwenden“ in den Android-Einstellungen. */
    fun openLocationSettings() {
        activity.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    }

    fun saveState(outState: Bundle) {
        // Wartet das erste Folgen noch auf die erste Position, gilt das als Folgen: nach dem Drehen weiter warten (Review PR #31).
        // Ebenso, solange die Karte lädt oder die Erlaubnis fehlt und der Wunsch zu folgen noch offen ist (TF-BLANKMAP).
        outState.putBoolean(KEY_FOLLOWING, following || waitingForStartFix || followOnFirstEnable)
        // Selbst gewähltes Folgen bleibt das auch über mehrere Neuaufbauten, solange keine frische Position kommt.
        outState.putBoolean(KEY_FOLLOWED, following || (followedBefore && (followOnFirstEnable || waitingForStartFix)))
        outState.putString(KEY_ROTATION, rotation.name)
        outState.putBoolean(KEY_BANNER_DISMISSED, bannerDismissed)
    }

    private fun granted(permission: String) = activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun prefs() = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    companion object {
        const val PREFS = "location"
        const val PREF_ASKED = "asked"
        const val PREF_ROTATION = "rotation_mode"
        const val KEY_FOLLOWING = "following"
        private const val KEY_FOLLOWED = "followed"
        const val KEY_ROTATION = "rotation"
        const val KEY_BANNER_DISMISSED = "bannerDismissed"
        const val FIX_CHECK_MS = 2_000L
        val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}

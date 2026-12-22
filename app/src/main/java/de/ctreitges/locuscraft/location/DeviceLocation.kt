package de.ctreitges.locuscraft.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import de.ctreitges.locuscraft.map.newestLastKnownLocation
import de.ctreitges.locuscraft.share.LocationFix

/**
 * Position direkt vom Handy, solange keine Karte geladen ist: Der Kartenmotor liefert sie sonst erst mit einer Karte, und
 * „Punkt hier“, „Standort teilen“, Kompass und Aufzeichnen würden für immer auf GPS warten (Prüfer TF-SHELL). Gemessen
 * wird mit [OwnLocationFeed]; hier kommen Höhe, Tempo und Alter dazu, die der Kompass und „Suche GPS“ brauchen.
 */
internal class DeviceLocation(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)
    private val feed = OwnLocationFeed(manager)
    private var running = false
    private var fineAtRequest = false

    /** Bleibt nach dem Anhalten stehen; ihr Alter entscheidet, ob sie noch gilt. */
    val fix: LocationFix? get() = feed.fix

    private var cached: Pair<LocationFix, Location>? = null

    val last: Location?
        get() {
            val fix = feed.fix ?: return null
            cached?.takeIf { it.first == fix }?.let { return it.second }
            return complete(fix).also { cached = fix to it }
        }

    /** Anmelden nur mit Erlaubnis und bei sichtbarer App; meldet bei geänderter Genauigkeit neu an. */
    fun setRunning(wanted: Boolean) {
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (wanted == running && (!wanted || fine == fineAtRequest)) return
        running = wanted
        fineAtRequest = fine
        if (wanted) feed.start() else feed.stop()
    }

    /** Android merkt sich dieselbe Messung vollständig; ist sie schon überholt, reichen Ort, Genauigkeit und Zeit. */
    private fun complete(fix: LocationFix): Location =
        manager.newestLastKnownLocation()?.takeIf {
            it.time == fix.timeMillis && it.latitude == fix.point.lat && it.longitude == fix.point.lon
        } ?: Location(LocationManager.GPS_PROVIDER).apply {
            latitude = fix.point.lat
            longitude = fix.point.lon
            fix.accuracyM?.let { accuracy = it }
            time = fix.timeMillis
            val ageMs = (System.currentTimeMillis() - fix.timeMillis).coerceAtLeast(0)
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - ageMs * 1_000_000
        }
}

package de.ctreitges.locuscraft

import android.content.Context
import android.content.Intent
import android.net.Uri
import de.ctreitges.locuscraft.io.GeoFileReader
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import java.util.UUID

/**
 * Einstiege von außen in den Kartenbildschirm: „Zur Karte“ nach einem Import, geteilte Kartendatei, Plan der
 * Debug-Probe. Aus MainActivity herausgelöst (Todo 01a23197-02b7), Verhalten unverändert.
 */
object AppIntents {
    /** Von außen (Import): Kartenbildschirm zeigen. */
    const val EXTRA_SHOW_MAP = "de.ctreitges.locuscraft.SHOW_MAP"
    private const val EXTRA_IMPORT_MAP = "de.ctreitges.locuscraft.IMPORT_MAP"
    private const val EXTRA_PLAN_TOKEN = "de.ctreitges.locuscraft.PLAN_TOKEN"
    private const val EXTRA_PLAN_POINTS = "de.ctreitges.locuscraft.PLAN_POINTS"
    private const val EXTRA_PLAN_PROFILE = "de.ctreitges.locuscraft.PLAN_PROFILE"

    /** Einmal-Kennung des letzten [importMapIntent]; lebt nur im Prozess, fremde Apps kennen sie nicht. */
    private var pendingMapToken: String? = null

    /** Einmal-Kennung des letzten [planIntent]; nur Aufrufer im eigenen Prozess (Debug-Probe) kennen sie. */
    private var pendingPlanToken: String? = null

    /**
     * Datei aus [importMapIntent] oder null: ohne passende Kennung (fremde App, schon übernommen, Neustart aus
     * „Zuletzt verwendet“) oder ohne `content://`. Die Kennung gilt nur einmal.
     */
    fun sharedMapUri(intent: Intent): Uri? {
        val token = intent.getStringExtra(EXTRA_IMPORT_MAP) ?: return null
        if (token != pendingMapToken) return null
        pendingMapToken = null
        return intent.data?.takeIf { GeoFileReader.isAllowedScheme(it.scheme) }
    }

    /** Kartendatei aus „Teilen/Öffnen mit“: vorhandene Karte nach vorn, Datei über den Karten-Import übernehmen. */
    fun importMapIntent(context: Context, uri: Uri): Intent = Intent(context, MainActivity::class.java)
        .setData(uri)
        .putExtra(EXTRA_IMPORT_MAP, UUID.randomUUID().toString().also { pendingMapToken = it })
        .addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )

    /**
     * Planer mit diesen Punkten öffnen (Debug-Probe für den Mengentest M2a Teil 3; die Probe selbst startet nur die
     * adb-Shell). [points] = lat, lon im Wechsel.
     */
    fun planIntent(context: Context, points: DoubleArray, profile: RoutingProfile): Intent =
        Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_PLAN_TOKEN, UUID.randomUUID().toString().also { pendingPlanToken = it })
            .putExtra(EXTRA_PLAN_POINTS, points)
            .putExtra(EXTRA_PLAN_PROFILE, profile.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** Plan aus [planIntent] oder null; fremde Intents ohne Kennung zählen nicht, die Kennung gilt nur einmal. */
    fun planFrom(intent: Intent): Pair<List<GeoPoint>, RoutingProfile>? {
        val token = intent.getStringExtra(EXTRA_PLAN_TOKEN) ?: return null
        if (token != pendingPlanToken) return null
        pendingPlanToken = null
        val coords = intent.getDoubleArrayExtra(EXTRA_PLAN_POINTS) ?: return null
        val points = (0 until coords.size / 2).map { GeoPoint(coords[2 * it], coords[2 * it + 1]) }
        val profile = RoutingProfile.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_PLAN_PROFILE) } ?: RoutingProfile.HIKING
        return points to profile
    }
}

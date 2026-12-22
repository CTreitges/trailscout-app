package de.ctreitges.locuscraft.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import de.ctreitges.locuscraft.location.LocationController

/** Merkt sich die einmaligen Hinweise in den Einstellungen der App. */
class FirstRunPrefs(private val prefs: SharedPreferences) : FirstRunMemory {
    override var notificationsAsked by flag("notifications_asked")
    override var powerSavingShown by flag("power_saving_shown")

    private fun flag(key: String) = object : kotlin.properties.ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = prefs.getBoolean(key, false)
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
    }

    companion object {
        const val NAME = "first_run"
    }
}

/**
 * Verbindet [FirstRunSteps] mit Android. Im onCreate anlegen: Die Erlaubnis-Abfragen müssen vor onStart angemeldet
 * sein; ihre Antwort kommt nach dem Drehen in der neuen Activity an, darum steht der Zweck im Bundle
 * ([FirstRunSteps.saveState]).
 */
// Context7: Activity Result API — registerForActivityResult vor STARTED, RequestMultiplePermissions/RequestPermission.
class FirstRunController(
    private val activity: ComponentActivity,
    private val location: LocationController,
    onReady: (FirstRunPurpose) -> Unit,
    onRefused: (FirstRunPurpose) -> Unit,
) {
    private val askLocation = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        location.refreshAccess()
        steps.onLocationAnswer()
    }
    private val askNotifications = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        steps.onNotificationsAnswer()
    }
    val steps: FirstRunSteps = FirstRunSteps(
        memory = FirstRunPrefs(activity.getSharedPreferences(FirstRunPrefs.NAME, Context.MODE_PRIVATE)),
        facts = ::facts,
        ask = ::ask,
        onReady = onReady,
        onRefused = onRefused,
    )

    private fun facts() = FirstRunFacts(
        access = location.access,
        notifications = activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        powerSaving = activity.getSystemService(PowerManager::class.java).isPowerSaveMode,
    )

    private fun ask(step: FirstRunStep) = when (step) {
        FirstRunStep.LOCATION -> askLocation.launch(LocationController.LOCATION_PERMISSIONS)
        FirstRunStep.NOTIFICATIONS -> askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        FirstRunStep.POWER_SAVING -> openPowerSettings()
    }

    private fun openPowerSettings() {
        try {
            activity.startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
        } catch (e: ActivityNotFoundException) {
            activity.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}

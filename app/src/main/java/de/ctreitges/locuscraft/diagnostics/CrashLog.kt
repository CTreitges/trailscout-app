package de.ctreitges.locuscraft.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import de.ctreitges.locuscraft.AppInfo
import de.ctreitges.locuscraft.BuildConfig
import de.ctreitges.locuscraft.R
import java.io.File

/** Schreibt den Absturz auf und gibt ihn danach an Android weiter; ein Fehler dabei ändert am Absturz nichts. */
internal class CrashHandler(
    private val file: File,
    private val version: String,
    private val next: Thread.UncaughtExceptionHandler?,
    private val now: () -> Long = System::currentTimeMillis,
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, error: Throwable) {
        try {
            file.parentFile?.mkdirs()
            file.writeText(CrashReport.trace(error, now(), version))
        } catch (_: Throwable) {
            // Speicher voll o. Ä.: Der Absturz selbst geht vor.
        } finally {
            next?.uncaughtException(thread, error)
        }
    }
}

/**
 * Letzter Absturz, nur auf diesem Handy (V18): eigene Aufrufliste aus [CrashHandler] und die letzten Prozessenden laut
 * Android. Die App schickt nichts von selbst; weitergegeben wird nur über [shareIntent] nach einem Tippen.
 */
// Context7: Android ActivityManager.getHistoricalProcessExitReasons / ApplicationExitInfo (ab API 30).
class CrashLog(context: Context) {
    private val app = context.applicationContext
    private val file = File(app.filesDir, FILE)
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** In jedem Einstieg aufrufen (Activity, Dienst): Jeder kann den Prozess allein starten. Abstürze vor dem allerersten Aufruf (ältere Version) werden nicht gemeldet. */
    fun install() {
        if (!prefs.contains(KEY_SEEN)) markSeen()
        if (Thread.getDefaultUncaughtExceptionHandler() is CrashHandler) return
        Thread.setDefaultUncaughtExceptionHandler(CrashHandler(file, VERSION, Thread.getDefaultUncaughtExceptionHandler()))
    }

    /** Neuer Absturz seit dem letzten [markSeen]? Liest vom Speicher, nicht im Haupt-Thread aufrufen. */
    fun hasUnseen(): Boolean = CrashReport.unseen(ends(), prefs.getLong(KEY_SEEN, 0)) != null

    fun markSeen() = prefs.edit().putLong(KEY_SEEN, System.currentTimeMillis()).apply()

    /** Bericht zum Ansehen und Teilen; null = kein Absturz bekannt. Nicht im Haupt-Thread aufrufen. */
    fun report(): String? = CrashReport.text(
        device = "$VERSION · Android ${Build.VERSION.RELEASE} · ${Build.MODEL}",
        ends = ends(),
        trace = try {
            file.takeIf(File::isFile)?.readText()
        } catch (_: java.io.IOException) {
            null
        },
    )

    private fun ends(): List<ProcessEnd> = app.getSystemService(ActivityManager::class.java)
        .getHistoricalProcessExitReasons(app.packageName, 0, MAX_ENDS)
        .map { ProcessEnd(it.timestamp, reasonName(it.reason), it.reason in CRASHES) }

    companion object {
        internal const val FILE = "diagnostics/crash.txt"
        internal const val PREFS = "diagnostics"
        internal const val KEY_SEEN = "seen_until"
        private const val MAX_ENDS = 10
        private val VERSION = "${AppInfo.NAME} ${BuildConfig.VERSION_NAME}"
        private val CRASHES = setOf(
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        )

        private fun reasonName(reason: Int): String = when (reason) {
            ApplicationExitInfo.REASON_CRASH -> "CRASH"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
            ApplicationExitInfo.REASON_ANR -> "ANR"
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
            ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
            ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
            ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
            else -> "REASON_$reason"
        }

        fun shareIntent(context: Context, report: String): Intent = Intent.createChooser(
            Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.first_crash_title))
                .putExtra(Intent.EXTRA_TEXT, report),
            null,
        )
    }
}

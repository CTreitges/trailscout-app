package de.ctreitges.locuscraft

/** Reine Kotlin-Logik ohne Android-Abhängigkeit, damit der CI-Unit-Test etwas Echtes prüft. */
object AppInfo {
    const val NAME = "TrailScout"

    /** Version kommt vom Aufrufer (BuildConfig.VERSION_NAME), damit sie nicht von versionName abweicht. */
    fun greeting(version: String): String = "$NAME $version"
}

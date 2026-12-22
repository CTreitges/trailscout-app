import javax.inject.Inject

// Context7: Jetpack Compose (developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler)
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
}

android {
    namespace = "de.ctreitges.locuscraft"
    // Context7: AGP „Specify compileSdk minor API level“ — Compose 1.13 verlangt 37.1+
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "de.ctreitges.locuscraft"
        minSdk = 34 // Zielgerät Pixel 9 (Android ≥ 14)
        targetSdk = 37
        // Fortlaufend aus der CI (Laufnummer von build.yml): Android nimmt nur gleiche oder höhere Nummern als Update an,
        // und am Handy ist ablesbar, welcher Commit läuft. build.yml umbenennen setzt die Laufnummer zurück!
        versionCode = providers.environmentVariable("TS_VERSION_CODE").orNull?.toInt() ?: 1
        versionName = "1.0.0-" + (providers.environmentVariable("TS_COMMIT").orNull?.take(7) ?: "lokal")
    }

    // Context7: AGP „Sign your app“ — Passwörter aus Umgebungsvariablen statt im Build-Skript.
    // Der feste Schlüssel gilt für beide Fassungen, damit APK-Updates auf dem Pixel ohne Deinstallation (und ohne
    // Datenverlust) gehen. Die CI baut ohne ihn und unterschreibt erst nach den Tests im Job „sign“ (build.yml).
    // Lokal ohne Variablen: Debug mit dem Standard-Debug-Schlüssel, Release unsigniert.
    signingConfigs {
        getByName("debug") {
            providers.environmentVariable("LC_KEYSTORE_FILE").orNull?.let { path ->
                val password = providers.environmentVariable("LC_KEYSTORE_PASSWORD").get()
                storeFile = file(path)
                storePassword = password
                keyAlias = "locuscraft"
                keyPassword = password
            }
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = false
            // Der Name „debug“ täuscht: Es ist der feste Schlüssel der App, nie der Standard-Debug-Schlüssel.
            if (providers.environmentVariable("LC_KEYSTORE_FILE").isPresent) signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Robolectric (Migrationstest) braucht Ressourcen und Assets der App, u. a. die Room-Schemas.
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Echte Route im Unit-Test (A2): die Kachel E5_N50 (183 MB) lädt CI in LC_SEGMENT_DIR; BRouter braucht Heap.
        unitTests.all { it.maxHeapSize = "1g" }
    }
    buildFeatures {
        compose = true
        buildConfig = true // VERSION_NAME für die Anzeige, eine Quelle statt Kopie
    }
}

// Context7: Room 3.0 „Test migrations“ — das Room-Gradle-Plugin exportiert die Schemas nach app/schemas
// (eingecheckt); CI prüft, dass die eingecheckten Schemas zum Code passen.
room3 {
    schemaDirectory("$projectDir/schemas")
}

/**
 * Das Room-Plugin legt die Schemas nur Geräte-Tests (androidTest) bei; Robolectric liest die Assets der App-Variante.
 * Deshalb kopiert diese Aufgabe app/schemas als erzeugten Asset-Ordner in die Debug-Variante (wenige KB im Debug-APK).
 */
abstract class RoomSchemaAssets : DefaultTask() {
    @get:InputDirectory
    abstract val schemas: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun copy() {
        files.sync {
            from(schemas)
            into(output)
        }
    }
}

val roomSchemaAssets = tasks.register<RoomSchemaAssets>("roomSchemaAssets") {
    schemas.set(layout.projectDirectory.dir("schemas"))
    // app/schemas ist auch Ausgabe der Room-Kopieraufgabe: erst danach lesen.
    mustRunAfter(tasks.matching { it.javaClass.name.contains("RoomSchemaCopyTask") })
}

// Context7: AGP Variant API — sources.assets.addGeneratedSourceDirectory(taskProvider, Task::outputDir).
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(roomSchemaAssets, RoomSchemaAssets::output)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // Context7: Compose Testing „Setup“ — ui-test-manifest (debug) stellt die Activity für createComposeRule() bereit.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    // Context7: MapLibre Native Android (org.maplibre.gl:android-sdk) — Kartenanzeige, ADR 0001
    implementation(libs.maplibre.android.sdk)
    // Context7: Mapsforge (/mapsforge/mapsforge) Integration.md — map-android zieht map-reader, map, core und
    // androidsvg nach; themes bringt den eingebauten Stil. Karten und Elevate-Stil kommen nie ins APK.
    implementation(libs.mapsforge.map.android)
    implementation(libs.mapsforge.themes)
    // Context7: Room 3.0 (developer.android.com/training/data-storage/room/migration-2-to-3) — nur KSP, DAO suspend
    implementation(libs.androidx.room3.runtime)
    ksp(libs.androidx.room3.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    // Context7: AGP „Add build dependencies“ — lokale Binär-Abhängigkeit per files(...).
    // BRouter 1.7.10 als geprüftes Release-JAR (ADR 0003 R1, Prüfsumme und Herkunft: app/libs/README.md).
    implementation(files("libs/brouter-1.7.10-ro.jar"))

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // Context7: Room 3.0 „Test migrations“ — MigrationTestHelper mit AndroidSQLiteDriver; lokal per Robolectric.
    testImplementation(libs.androidx.room3.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    // Context7: Compose Testing „Setup“ — Oberflächen-Tests lokal per Robolectric (createComposeRule, v2).
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}

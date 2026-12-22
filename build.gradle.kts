// Context7: Android Gradle Plugin 9.5 — built-in Kotlin; KGP-Version über den Buildscript-Classpath gewählt,
// damit Kotlin und Compose-Compiler-Plugin dieselbe Version haben (AGP 9.0–9.5 bringt sonst KGP 2.2.10).
buildscript {
    dependencies {
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room3) apply false
}

// Plugins are declared here so they share one classloader (required for AGP's built-in Kotlin).
plugins {
    kotlin("jvm") version "2.5.0" apply false
    id("com.android.application") apply false
    id("org.jetbrains.kotlin.plugin.compose") apply false
    id("com.google.devtools.ksp") apply false
    id("androidx.room") apply false
}

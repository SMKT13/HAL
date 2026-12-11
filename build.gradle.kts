// Plugins are declared here so they share one classloader (required for AGP's built-in Kotlin).
plugins {
    kotlin("jvm") version "2.5.0" apply false
    id("com.android.application") apply false
    id("org.jetbrains.kotlin.plugin.compose") apply false
    id("com.google.devtools.ksp") apply false
    id("androidx.room") apply false
    id("dev.detekt") version "2.0.0-alpha.8"
}

// Static analysis over both modules. Existing findings are recorded in the baseline so that
// only new issues fail the build; the baseline should shrink over time, never grow.
detekt {
    source.setFrom(files("core/src/main/kotlin", "app/src/main/kotlin"))
    buildUponDefaultConfig = true
    parallel = true
    config.setFrom(file("config/detekt/detekt.yml"))
    baseline = file("config/detekt/baseline.xml")
}

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("com.android.application") version "9.5.3"
        id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
        id("org.jetbrains.kotlin.plugin.serialization") version "2.5.0"
        id("com.google.devtools.ksp") version "2.3.15"
        id("androidx.room") version "2.8.5"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Google's Maven Central mirror, only for Robolectric's large native-graphics jar
        // (repo1 rate-limits it). Used by the screenshot tests.
        exclusiveContent {
            forRepository { maven("https://maven-central.storage-download.googleapis.com/maven2") }
            filter { includeModule("org.robolectric", "nativeruntime-dist-compat") }
        }
    }
}

rootProject.name = "Vimana"

// :core is pure Kotlin/JVM (calculations, accounting, risk) and always builds.
include(":core")

// :app needs the Android SDK. It is included only when an SDK is configured,
// so the core engine stays buildable and testable on any JVM machine.
val sdkConfigured = System.getenv("ANDROID_HOME") != null ||
    System.getenv("ANDROID_SDK_ROOT") != null ||
    file("local.properties").let { it.exists() && it.readText().contains("sdk.dir") }
if (sdkConfigured) include(":app")

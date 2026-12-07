// Top-level build file for Eskimo Auto.
// Same proven setup as the other apps built here (Gradle 8.7, AGP 8.5.2, Kotlin 1.9.24,
// Compose via composeOptions — no separate compose plugin, so the project
// also builds in AndroidIDE on a phone).
//
// NOTE: settings-only blocks (pluginManagement, dependencyResolutionManagement,
// rootProject.name, include) must live in settings.gradle.kts ONLY. They were
// duplicated here by mistake and made Gradle fail at configuration time, which
// is why CI runs #1-#10 all failed in the "Run unit tests" step.
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
}

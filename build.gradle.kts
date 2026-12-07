// Top-level build file for Eskimo Auto.
// Same proven setup as the other apps built here (Gradle 8.7, AGP 8.5.2, Kotlin 1.9.24,
// Compose via composeOptions — no separate compose plugin, so the project
// also builds in AndroidIDE on a phone).
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
}
pluginManagement {
    repositories {
        google()
        // Google's mirror of Maven Central. repo.maven.apache.org sometimes
        // drops the TLS handshake on a phone / mobile network in AndroidIDE
        // ("Remote host terminated the handshake"). This mirror serves the
        // same files over Google's servers and usually works when the
        // direct Maven Central one fails. It is tried first, Maven Central
        // stays as a fallback.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
    }
}
rootProject.name = "Eskimo Auto"
include(":app")

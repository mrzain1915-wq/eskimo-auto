pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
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

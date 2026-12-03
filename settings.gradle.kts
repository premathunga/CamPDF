// v3.17.1: Maven Central answers GitHub's shared runners with "429 Too Many Requests" when many builds download at
// once. Google's mirror of Maven Central is tried first, so a fresh build (new AGP / Kotlin) does not depend on it.
// Build-time only: the app itself still has no INTERNET permission.
val centralMirror = "https://maven-central.storage-download.googleapis.com/maven2/"

pluginManagement {
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven(centralMirror)
        mavenCentral()
    }
}
rootProject.name = "CamPDF"
include(":app")

plugins {
    // v3.17: Google Play needs targetSdk 36 -> AGP 8.13 (max API 36.1, needs Gradle 8.13, JDK 17),
    // Kotlin 2.2 with the Compose compiler as a Kotlin plugin (no more composeOptions)
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.2.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20" apply false
}

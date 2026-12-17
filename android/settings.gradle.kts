pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        maven("https://maven.google.com")
    }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven("https://maven.google.com")
    }
}
rootProject.name = "tvrdy-sachy"
include(":core")
// The Android app module needs the Android SDK; opt in with -PwithApp.
if (providers.gradleProperty("withApp").isPresent) include(":app")

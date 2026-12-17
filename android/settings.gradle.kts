pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}
rootProject.name = "tvrdy-sachy"
include(":core")
// The Android app module needs the Android SDK; opt in with -PwithApp.
if (providers.gradleProperty("withApp").isPresent) include(":app")

plugins {
    kotlin("jvm") version "2.0.21" apply false
    kotlin("plugin.serialization") version "2.0.21" apply false
}
// Android plugins are declared in :app so the pure-Kotlin :core builds without the Android SDK.

plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}


dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    // Optional: path to a desktop Stockfish binary for the engine integration test.
    systemProperty("stockfish.path", System.getProperty("stockfish.path") ?: System.getenv("STOCKFISH_PATH") ?: "")
}

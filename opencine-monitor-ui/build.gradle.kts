// OpenCine :monitor-ui (Apache-2.0) skompilowany na desktop. `src/upstream` to kopia bez zmian,
// `src/shim` dostarcza desktopowe odpowiedniki kilku API Androida, których ten kod używa.
plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}

sourceSets.main {
    kotlin.srcDirs("src/upstream/kotlin", "src/shim/kotlin", "src/generated/kotlin")
    resources.srcDirs("src/upstream/resources")
}

dependencies {
    api(project(":opencine-media"))
    api(compose.desktop.common)
    api("org.jetbrains.compose.material3:material3:1.13.0")
}

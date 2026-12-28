import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}

// Screens shared with the Android app.
sourceSets.main { kotlin.srcDir(rootProject.file("ui/kotlin")) }

dependencies {
    implementation(project(":pixboom"))
    implementation(project(":opencine-monitor-ui"))
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
}

compose.desktop {
    application {
        mainClass = "org.opensparkcine.desktop.MainKt"
        // Without these the JVM sizes its heap from the machine's RAM and reserves gigabytes.
        jvmArgs("-Xms32m", "-Xmx384m", "-XX:+UseSerialGC", "-Xss512k")
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "OpenSparkCine"
            packageVersion = "0.1.0"
            modules("java.desktop", "java.prefs", "jdk.crypto.ec", "jdk.unsupported")
            windows { iconFile.set(project.file("icon.ico")) }
        }
    }
}

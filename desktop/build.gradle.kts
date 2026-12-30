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

// The version is written once, in the app's own sources.
val appVersion = Regex("APP_VERSION: String = \"(.+)\"")
    .find(rootProject.file("ui/kotlin/org/opensparkcine/desktop/AppVersion.kt").readText())!!.groupValues[1]
compose.desktop {
    application {
        mainClass = "org.opensparkcine.desktop.MainKt"
        // Without these the JVM sizes its heap from the machine's RAM and reserves gigabytes.
        jvmArgs("-Xms32m", "-Xmx384m", "-XX:+UseSerialGC", "-Xss512k", "--enable-native-access=ALL-UNNAMED")
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Dmg)
            packageName = "OpenSparkCine"
            packageVersion = appVersion
            modules("java.desktop", "java.prefs", "jdk.crypto.ec", "jdk.unsupported")
            windows { iconFile.set(project.file("icon.ico")) }
            macOS {
                bundleID = "org.opensparkcine"
                // macOS refuses a version that starts with zero, so 0.2.5 is packaged as 1.2.5.
                packageVersion = "1." + appVersion.substringAfter('.')
                // Made from the app icon by the release workflow.
                project.file("icon.icns").takeIf { it.exists() }?.let { iconFile.set(it) }
                infoPlist {
                    extraKeysRawXml = "<key>NSLocalNetworkUsageDescription</key>" +
                        "<string>OpenSparkCine talks to the Pixboom Spark camera over its Wi-Fi network.</string>"
                }
            }
        }
    }
}

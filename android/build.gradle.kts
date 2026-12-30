plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}

// The version is written once, in the app's own sources.
val appVersion = Regex("APP_VERSION: String = \"(.+)\"")
    .find(rootProject.file("ui/kotlin/org/opensparkcine/desktop/AppVersion.kt").readText())!!.groupValues[1]
android {
    namespace = "org.opensparkcine.android"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "org.opensparkcine"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = appVersion
    }
    buildFeatures { compose = true }
    // The build to use on the phone: debug builds of Compose stutter, most of all right after start.
    buildTypes { getByName("release") { signingConfig = signingConfigs.getByName("debug") } }
    lint { checkReleaseBuilds = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Screens shared with the Windows app.
    sourceSets["main"].kotlin.srcDir(rootProject.file("ui/kotlin"))
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

// OkHttp 5.4+ wants compileSdk 37; the installed platform is 36.
configurations.configureEach { resolutionStrategy.force("com.squareup.okhttp3:okhttp:5.1.0") }

dependencies {
    // Android ships org.json itself.
    implementation(project(":pixboom")) { exclude(group = "org.json") }
    implementation(project(":opencine-monitor-ui-android"))
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    // Reading the camera Wi-Fi screen. The model is bundled: that network has no internet.
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}
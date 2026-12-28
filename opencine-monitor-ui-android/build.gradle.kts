// OpenCine :monitor-ui (Apache-2.0) as the Android library it is; `src/main` is an unchanged copy.
plugins {
    id("com.android.library")
    kotlin("plugin.compose")
}

android {
    namespace = "com.opencapture.monitorui"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig { minSdk = 29 }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":opencine-media"))
    api(platform("androidx.compose:compose-bom:2026.06.01"))
    api("androidx.compose.material3:material3")
}
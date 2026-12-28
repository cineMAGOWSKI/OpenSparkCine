pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "opensparkcine"

// opencine-core: kontrakty OpenCine (vendored). pixboom: integracja kamery, bez UI.
// desktop: aplikacja Windows.
include(":opencine-core", ":opencine-media", ":opencine-monitor-ui", ":pixboom", ":desktop")

// The Android app needs an Android SDK; without one the Windows build works as before.
if (System.getenv("ANDROID_HOME") != null || file("local.properties").exists()) {
    include(":android", ":opencine-monitor-ui-android")
}

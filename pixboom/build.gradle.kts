// Integracja Pixboom Spark: protokół, sesja kamery i analiza obrazu. Bez UI i bez API desktopowych,
// żeby Android mógł użyć tego modułu bez zmian (tam org.json dostarcza system).
plugins {
    kotlin("jvm")
}

dependencies {
    api(project(":opencine-core"))
    api("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.json:json:20260814")
    testImplementation(kotlin("test-junit"))
}

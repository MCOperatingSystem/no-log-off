pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/") { name = "Fabric" }
        maven("https://maven.kikugie.dev/releases") { name = "KikuGie Releases" }
        maven("https://maven.kikugie.dev/snapshots") { name = "KikuGie Snapshots" }
        // Google's copy of Maven Central instead of Maven Central, which answers 429 when several builds run at once
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "Maven Central (Google mirror)" }
        gradlePluginPortal()
    }
}

plugins {
    id("dev.kikugie.stonecutter") version "0.10.1"
    // the right Loom for each Minecraft version (remapping Loom before 26.1, plain Loom after)
    id("dev.kikugie.loom-back-compat") version "0.4.3"
}

// One jar per Minecraft version. Settings for each are in stonecutter.properties.toml.
stonecutter {
    create(rootProject) {
        versions("26.4", "26.3", "26.2", "26.1.2", "26.1.1", "26.1", "1.21.11")
        vcsVersion = "26.3"
    }
}

rootProject.name = "no-log-off"

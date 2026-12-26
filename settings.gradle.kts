pluginManagement {
    repositories {
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        maven("https://maven.fabricmc.net/")
        maven("https://maven.neoforged.net/releases/")
        maven("https://maven.minecraftforge.net/")
        maven("https://maven.kikugie.dev/releases")
        // Google's Maven Central mirror ahead of Central (429s under load); -Pneroland.centralMirror=false skips it.
        if (providers.gradleProperty("neroland.centralMirror").orNull?.trim()?.lowercase() != "false") {
            maven {
                name = "MavenCentralMirror"
                url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
                mavenContent { releasesOnly() }
            }
        }
        // The portal before Central: plugin markers (foojay, Forge's renamer) are only there, and asking Central for
        // them first fails the build when Central answers 429.
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "neroland-gradle"

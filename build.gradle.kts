plugins {
    `kotlin-dsl`
    `maven-publish`
}

// group and version come from gradle.properties.

kotlin { jvmToolchain(25) }

dependencies {
    // The plugins the conventions configure. Their versions are pinned here, once, for every mod: a mod's
    // settings.gradle.kts applies za.co.neroland.settings and gets all of them on its build classpath.
    implementation("org.gradle.toolchains.foojay-resolver-convention:org.gradle.toolchains.foojay-resolver-convention.gradle.plugin:1.0.0")
    implementation("dev.kikugie.stonecutter:dev.kikugie.stonecutter.gradle.plugin:0.10.1")
    implementation("net.neoforged.moddev:net.neoforged.moddev.gradle.plugin:2.0.150")
    implementation("net.fabricmc.fabric-loom:net.fabricmc.fabric-loom.gradle.plugin:1.20.2")
    implementation("net.fabricmc.fabric-loom-remap:net.fabricmc.fabric-loom-remap.gradle.plugin:1.20.2")
    implementation("net.minecraftforge.gradle:net.minecraftforge.gradle.gradle.plugin:7.0.42")
    implementation("net.minecraftforge.jarjar:net.minecraftforge.jarjar.gradle.plugin:0.2.3")
    implementation("net.minecraftforge.renamer:net.minecraftforge.renamer.gradle.plugin:1.2.0")
}

publishing {
    // `publishToMavenLocal` for local development; `publish` pushes to GitHub Packages. Credentials: gpr.user /
    // gpr.key, else GITHUB_ACTOR / GITHUB_TOKEN, read lazily so a build without them still works.
    repositories {
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/Neroland/neroland-gradle")
            credentials {
                username = providers.gradleProperty("gpr.user").orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
                password = providers.gradleProperty("gpr.key").orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
            }
        }
    }
}

package za.co.neroland.gradle

import org.gradle.api.artifacts.dsl.RepositoryHandler
import org.gradle.api.provider.ProviderFactory
import java.net.URI

// Google's mirror of Maven Central, consulted before repo.maven.apache.org, which answers parallel CI builds of the
// whole matrix with HTTP 429. Central itself stays as the fallback for anything the mirror has not got (Gradle moves
// on after a 404). `-Pneroland.centralMirror=false` (or the same key in gradle.properties) turns the mirror off.

object CentralMirror {
    const val URL = "https://maven-central.storage-download.googleapis.com/maven2/"
    const val PROPERTY = "neroland.centralMirror"

    /**
     * Groups that are never on Maven Central: they come from their own repositories (Mojang, Fabric, NeoForge,
     * Forge, BlameJared, CurseMaven, TerraformersMC, Stonecutter, GitHub Packages). The mirror is never asked for
     * them. Excluding a group here can only skip the mirror; `mavenCentral()` skips only [NERO_GROUP].
     */
    val NON_CENTRAL_GROUPS = listOf(
        """net\.minecraft(\..+)?""",
        """com\.mojang(\..+)?""",
        """net\.fabricmc(\..+)?""",
        """net\.neoforged(\..+)?""",
        """net\.minecraftforge(\..+)?""",
        """cpw\.mods(\..+)?""",
        """de\.oceanlabs\.mcp(\..+)?""",
        """mezz(\..+)?""",
        """curse\.maven(\..+)?""",
        """dev\.emi(\..+)?""",
        """dev\.kikugie(\..+)?""",
        """za\.co\.neroland(\..+)?""",
    )

    /**
     * Neroland Core and the sibling mods, published only to GitHub Packages (or mavenLocal). Forge nodes read them
     * through an Ivy repository with artifact-only metadata, and Gradle keeps searching later repositories for a
     * module with real metadata, so without this filter every Forge build asked Maven Central for each Neroland
     * artifact and failed outright when Central answered HTTP 429.
     */
    const val NERO_GROUP = """za\.co\.neroland(\..+)?"""

    /** On unless the `neroland.centralMirror` Gradle property is `false`. */
    fun enabled(providers: ProviderFactory): Boolean =
        providers.gradleProperty(PROPERTY).orNull?.trim()?.lowercase() != "false"
}

/** The Maven Central mirror (when enabled), then `mavenCentral()`. Use in place of a bare `mavenCentral()`. */
fun RepositoryHandler.nerolandMavenCentral(providers: ProviderFactory) {
    if (CentralMirror.enabled(providers)) {
        maven {
            name = "MavenCentralMirror"
            url = URI(CentralMirror.URL)
            mavenContent {
                releasesOnly()
                CentralMirror.NON_CENTRAL_GROUPS.forEach { excludeGroupByRegex(it) }
            }
        }
    }
    mavenCentral {
        mavenContent { excludeGroupByRegex(CentralMirror.NERO_GROUP) }
    }
}

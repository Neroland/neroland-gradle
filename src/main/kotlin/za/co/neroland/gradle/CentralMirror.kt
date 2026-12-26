package za.co.neroland.gradle

import org.gradle.api.artifacts.dsl.RepositoryHandler
import org.gradle.api.artifacts.repositories.MavenArtifactRepository
import org.gradle.api.provider.ProviderFactory
import java.net.URI

// Google's mirror of Maven Central, consulted before repo.maven.apache.org, which answers parallel CI builds of the
// whole matrix with HTTP 429. Central itself stays as the fallback for anything the mirror has not got (Gradle moves
// on after a 404). `-Pneroland.centralMirror=false` (or the same key in gradle.properties) turns the mirror off.

object CentralMirror {
    const val URL = "https://maven-central.storage-download.googleapis.com/maven2/"
    const val PROPERTY = "neroland.centralMirror"

    /**
     * Groups that are not taken from Maven Central: they come from their own repositories (Mojang, Fabric, NeoForge,
     * Forge, BlameJared, CurseMaven, TerraformersMC, Stonecutter, GitHub Packages). The mirror is
     * never asked for them, and neither is Central itself ([skipOnCentral]), apart from `dev.kikugie`.
     * Fabric and NeoForge also put a few tools on Central, but their own mavens carry the same files.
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
        KIKUGIE_GROUP,
        """za\.co\.neroland(\..+)?""",
    )

    /**
     * What Loom makes on this machine and reads back from its cache folders: mods remapped for an obfuscated line
     * (`remapped.<group>`) and the layered mappings (`loom:mappings`). No remote repository can have them.
     */
    val LOCAL_GROUPS = listOf("""remapped\..+""", "loom")

    /** `dev.kikugie` has libraries on Central and its own maven is a plugin repository only, so Central keeps it. */
    private const val KIKUGIE_GROUP = """dev\.kikugie(\..+)?"""

    /**
     * Neroland Core and the sibling mods, published only to GitHub Packages (or mavenLocal). Forge nodes read them
     * through an Ivy repository with artifact-only metadata, and Gradle keeps searching later repositories for a
     * module with real metadata, so without this filter every Forge build asked Maven Central for each Neroland
     * artifact and failed outright when Central answered HTTP 429.
     */
    const val NERO_GROUP = """za\.co\.neroland(\..+)?"""

    private val CENTRAL_URLS = setOf("https://repo.maven.apache.org/maven2", "https://repo1.maven.org/maven2")

    /** Whether [repo] is Maven Central itself (not the mirror), whoever declared it. */
    fun isCentral(repo: MavenArtifactRepository): Boolean = repo.url.toString().trimEnd('/') in CENTRAL_URLS

    /** Stops [repo], which is Central, from being asked for groups that come from their own repositories. */
    fun skipOnCentral(repo: MavenArtifactRepository) {
        repo.content {
            NON_CENTRAL_GROUPS.filter { it != KIKUGIE_GROUP }.forEach { excludeGroupByRegex(it) }
        }
    }

    /** Stops [repo] from being asked for [LOCAL_GROUPS]. */
    fun skipLocalGroups(repo: MavenArtifactRepository) {
        repo.content { LOCAL_GROUPS.forEach { excludeGroupByRegex(it) } }
    }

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
    mavenCentral { CentralMirror.skipOnCentral(this) }
}

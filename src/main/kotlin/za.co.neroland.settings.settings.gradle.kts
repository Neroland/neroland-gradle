import dev.kikugie.stonecutter.settings.StonecutterSettingsExtension
import org.gradle.api.artifacts.repositories.MavenArtifactRepository
import za.co.neroland.gradle.CentralMirror
import za.co.neroland.gradle.NerolandSettingsExtension

// za.co.neroland.settings: the Stonecutter version tree every Neroland mod uses.
//
//   branch  -> loader   (fabric, neoforge, forge) : its own dir + build.gradle.kts
//   version -> MC build (every entry of mc_versions) : a real subproject per cell (:<loader>:<mc>)
//
// `common` is NOT a node: it is shared source pulled into every node by the controller. The plugin versions
// (Stonecutter, ModDevGradle, Loom, ForgeGradle, JarJar, Renamer, foojay) come from this plugin's own
// dependencies, so a mod's settings.gradle.kts lists none of them.

// Google's Maven Central mirror at the front of the plugin repositories, for plugins resolved after this one (the
// convention plugins themselves and everything they pin are resolved before this runs, through the repositories in
// the mod's own pluginManagement block; see the README). The project repositories get it from the controller.
// `neroland.centralMirror=false` turns it off.
if (CentralMirror.enabled(providers)) {
    val pluginRepos = settings.pluginManagement.repositories
    val present = pluginRepos.any { it is MavenArtifactRepository && it.url.toString() == CentralMirror.URL }
    if (!present) {
        val mirror = pluginRepos.maven {
            name = "MavenCentralMirror"
            url = java.net.URI(CentralMirror.URL)
            mavenContent {
                releasesOnly()
                CentralMirror.NON_CENTRAL_GROUPS.forEach { excludeGroupByRegex(it) }
            }
        }
        pluginRepos.remove(mirror)
        pluginRepos.addFirst(mirror)
    }
}

pluginManager.apply("org.gradle.toolchains.foojay-resolver-convention")
pluginManager.apply("dev.kikugie.stonecutter")

val nerolandSettings = extensions.create("neroland", NerolandSettingsExtension::class.java)

extensions.configure<StonecutterSettingsExtension> {
    // Kotlin DSL: the controller is stonecutter.gradle.kts and every node runs its branch's build.gradle.kts.
    kotlinController.set(true)
    centralScript.set("build.gradle.kts")
    create(rootProject) {
        // 1.21.x: one cell per API line. Each jar also declares the hotfix releases that share its API
        // (mc_floor_<v> in gradle.properties).
        val mcVersions = providers.gradleProperty("mc_versions").get().split(',')
        branch("fabric") { versions(mcVersions) }
        // A NeoForge or Forge cell exists only for lines that pin that loader (`neo_version_<mc>`,
        // `forge_version_<mc>`), so a line a loader has not released yet is simply left out of that branch and
        // added later with one property. Today: NeoForge from 1.20.2 (1.20.1 uses the Forge jar), Forge without
        // 1.20.5 (its 50.x line starts at 1.20.6) and without 26.4 (no Forge release yet).
        fun pinned(key: String, mc: String) = !providers.gradleProperty("${key}_$mc").orNull.isNullOrBlank()
        branch("neoforge") { versions(mcVersions.filter { pinned("neo_version", it) }) }
        branch("forge") { versions(mcVersions.filter { pinned("forge_version", it) }) }
        // Stonecutter reads this while the plugin is applied, before the mod's own `neroland { }` block runs, so
        // the reset point is settled here: the `neroland.vcsVersion` Gradle property, else the newest line in
        // mc_versions. The main target is always the newest line; every older line is a backport.
        val newest = NerolandSettingsExtension.newestLine(mcVersions)
        val vcsDefault = providers.gradleProperty("neroland.vcsVersion").orNull?.takeIf { it.isNotBlank() } ?: newest
        nerolandSettings.vcsVersion.convention(vcsDefault)
        vcsVersion.set(nerolandSettings.vcsVersion)
        // A repo still on an older main target builds, with a warning; `neroland.requireNewestMain=true` makes it a
        // failure (for CI once every repo is switched). Switching rewrites the `//?` comments in the sources, so it
        // is a Stonecutter switch in the repo itself (see the README).
        if (vcsDefault != newest) {
            val message = "Main target (neroland.vcsVersion) is $vcsDefault, but the newest Minecraft line in " +
                "mc_versions is $newest. Switch with stonecutterSwitchTo$newest, then remove neroland.vcsVersion " +
                "from gradle.properties and set minecraft_version=$newest."
            if (providers.gradleProperty("neroland.requireNewestMain").orNull == "true") {
                throw org.gradle.api.GradleException(message)
            }
            org.gradle.api.logging.Logging.getLogger("neroland").warn("WARNING: $message")
        }
    }
}

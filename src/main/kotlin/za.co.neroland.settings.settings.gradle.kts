import dev.kikugie.stonecutter.settings.StonecutterSettingsExtension
import za.co.neroland.gradle.NerolandSettingsExtension

// za.co.neroland.settings: the Stonecutter version tree every Neroland mod uses.
//
//   branch  -> loader   (fabric, neoforge, forge) : its own dir + build.gradle.kts
//   version -> MC build (every entry of mc_versions) : a real subproject per cell (:<loader>:<mc>)
//
// `common` is NOT a node: it is shared source pulled into every node by the controller. The plugin versions
// (Stonecutter, ModDevGradle, Loom, ForgeGradle, JarJar, Renamer, foojay) come from this plugin's own
// dependencies, so a mod's settings.gradle.kts lists none of them.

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
        // NeoForge 1.20.1 uses the Forge jar. NeoForge's own artifacts start at 1.20.2.
        branch("neoforge") { versions(mcVersions.filter { it !in listOf("1.20", "1.20.1") }) }
        // Forge has no 1.20.5 build (its 50.x line starts at Minecraft 1.20.6).
        branch("forge") { versions(mcVersions.filter { it != "1.20.5" }) }
        vcsVersion.set(nerolandSettings.vcsVersion)
    }
}

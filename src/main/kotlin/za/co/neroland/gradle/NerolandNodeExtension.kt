package za.co.neroland.gradle

import dev.kikugie.stonecutter.build.StonecutterBuildExtension
import org.gradle.api.Project

/**
 * Per-node facts and helpers (`nerolandNode` on every `:<loader>:<mc>` project), created by the loader
 * conventions. The mod's own loader script can read these and add metadata tokens.
 */
open class NerolandNodeExtension(private val project: Project, val loader: String) {
    private val sc = project.extensions.getByType(StonecutterBuildExtension::class.java)

    /** The node's Minecraft version (its Stonecutter version). */
    val mc: String = sc.current.version

    /** Minecraft before 26.1 ships obfuscated (Fabric needs mappings + remapJar there). */
    val obfuscated: Boolean = mc.startsWith("1.")

    /** Java release this node compiles for (17 / 21 / 25), set by the controller. */
    val javaRelease: Int get() = project.extensions.extraProperties["javaRelease"] as Int

    /**
     * Lowest Minecraft this jar accepts: the compiled version, or an older hotfix sibling
     * (`mc_floor_<mc>` in gradle.properties).
     */
    val mcFloor: String = prop("mc_floor_$mc") ?: mc

    /**
     * Upper bound of this cell's Minecraft range: `mc_ceiling_<mc>`, else the next minor line
     * (26.1.2 -> 26.2, 26.2 -> 26.3). Without it a jar built for one line loads on the next and dies on a
     * changed signature at runtime.
     */
    val mcCeiling: String = prop("mc_ceiling_$mc") ?: mc.split('.').let { "${it[0]}.${it[1].toInt() + 1}" }

    /** Extra template tokens for this node's mod metadata (merged over the defaults). */
    val tokens: MutableMap<String, Any?> = linkedMapOf()

    /** True when [mc] satisfies a Stonecutter predicate such as `"<1.20.5"`. */
    fun eval(predicate: String): Boolean = sc.eval(mc, predicate)

    /** A non-empty project property, or null. */
    fun prop(name: String): String? = project.findProperty(name)?.toString()?.takeIf { it.isNotEmpty() }

    /**
     * The Minecraft line whose build of sibling [id] this node compiles against: `<id>_mc_<loader>_<mc>`,
     * `<id>_mc_<mc>`, `siblings_mc_<loader>_<mc>`, `siblings_mc_<mc>`, else 1.20.5-1.20.6 use 1.21.1 and
     * everything else its own line.
     */
    fun siblingMc(id: String): String =
            prop("${id}_mc_${loader}_$mc") ?: prop("${id}_mc_$mc")
            ?: prop("siblings_mc_${loader}_$mc") ?: prop("siblings_mc_$mc")
            ?: (if (!eval("<1.20.5") && mc.startsWith("1.20.")) "1.21.1" else mc)

    /** `za.co.neroland.<id>:<id>-<loader>-<siblingMc>:<version>`. */
    fun siblingNotation(id: String, version: String, group: String = "za.co.neroland.$id"): String =
            "$group:$id-$loader-${siblingMc(id)}:$version"

    /**
     * Adds sibling [id] compile-only (never bundled or required). On obfuscated Fabric lines the sibling jar is
     * intermediary-named, so it goes through Loom's remap (`modCompileOnly`).
     */
    fun siblingCompileOnly(id: String, version: String) {
        val conf = if (loader == "fabric" && obfuscated) "modCompileOnly" else "compileOnly"
        project.dependencies.add(conf, siblingNotation(id, version))
    }
}

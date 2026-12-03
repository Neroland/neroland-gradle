package za.co.neroland.gradle

// Which JEI artifacts exist for Fabric on an obfuscated Minecraft line (1.20-1.21.11). Checked against the
// maven-metadata.xml of every mezz.jei artifact on maven.blamejared.com (2026-12-03):
//
//   jei-<mc>-common-api               every line JEI supports (official Mojang names)
//   jei-<mc>-common-api-intermediary  only 1.20.1 (from 15.18.0.78), 1.21.1 (from 19.16.5.187), 1.21.5 (from 21.3.0.17),
//                                     1.21.7, 1.21.8, 1.21.9, 1.21.10 and 1.21.11
//   jei-<mc>-fabric-api, jei-<mc>-fabric
//                                     every line except 1.21.4, and 1.21.5 only from 21.3.0.17
//   nothing at all                    1.20.3, 1.20.5, 1.21.2, 1.21.3, 1.21.6
//
// Where the intermediary common API is missing, JEI's Fabric jars are still intermediary-named, but their POMs point
// at the Mojang-named common API (and the full jar at its unmapped modules). Those lines compile against the plain
// common API and take the Fabric jars without their transitive dependencies (the runtime jar is a fat jar).

/** How a Fabric node on an obfuscated line consumes JEI. */
enum class JeiFabricLayout {
    /** `common-api-intermediary` + `fabric-api` through Loom's remap, `fabric` at dev runtime (the 0.1.x layout). */
    INTERMEDIARY_API,

    /** Mojang-named `common-api` as is; `fabric-api` / `fabric` through Loom's remap, non-transitive. */
    MOJMAP_API,

    /** `common-api` only: no Fabric JEI build for this line or version, or `jei_fabric_<mc>=false`. */
    COMMON_API_ONLY,

    /** JEI publishes nothing for this line: no dependency at all. */
    NONE,
}

object JeiFabric {
    /** Lines where JEI publishes no artifact at all. */
    private val noJei = setOf("1.20.3", "1.20.5", "1.21.2", "1.21.3", "1.21.6")

    /** First JEI version with `common-api-intermediary` per line; lines not listed have none. */
    private val intermediaryFrom = mapOf(
        "1.20.1" to "15.18.0.78",
        "1.21.1" to "19.16.5.187",
        "1.21.5" to "21.3.0.17",
        "1.21.7" to "0",
        "1.21.8" to "0",
        "1.21.9" to "0",
        "1.21.10" to "0",
        "1.21.11" to "0",
    )

    /** Lines without Fabric jars (`fabric-api` / `fabric`), or the first JEI version that has them. */
    private val fabricFrom = mapOf(
        "1.21.4" to null,
        "1.21.5" to "21.3.0.17",
    )

    /**
     * The layout for JEI [version] on obfuscated line [mc]. [fabricOptOut] is `jei_fabric_<mc>=false`, which still
     * forces the common API only. A line this table does not list with Fabric jars but no intermediary API keeps the
     * 0.1.x behaviour ([JeiFabricLayout.INTERMEDIARY_API]).
     */
    fun layout(mc: String, version: String, fabricOptOut: Boolean): JeiFabricLayout {
        if (mc in noJei) {
            return JeiFabricLayout.NONE
        }
        if (fabricOptOut) {
            return JeiFabricLayout.COMMON_API_ONLY
        }
        if (fabricFrom.containsKey(mc)) {
            val from = fabricFrom[mc] ?: return JeiFabricLayout.COMMON_API_ONLY
            if (compareVersions(version, from) < 0) {
                return JeiFabricLayout.COMMON_API_ONLY
            }
        }
        val known = mc in intermediaryFrom || mc in KNOWN_MOJMAP_LINES
        if (!known) {
            return JeiFabricLayout.INTERMEDIARY_API
        }
        val from = intermediaryFrom[mc] ?: return JeiFabricLayout.MOJMAP_API
        return if (compareVersions(version, from) >= 0) JeiFabricLayout.INTERMEDIARY_API else JeiFabricLayout.MOJMAP_API
    }

    /** Lines with Fabric jars but no intermediary common API. */
    private val KNOWN_MOJMAP_LINES = setOf("1.20", "1.20.2", "1.20.4", "1.20.6", "1.21", "1.21.4")

    /** Numeric, dot-separated comparison (`21.4.0.27` > `21.3.0.17`); non-numeric parts count as 0. */
    fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val c = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
            if (c != 0) {
                return c
            }
        }
        return 0
    }
}

package za.co.neroland.gradle

import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import javax.inject.Inject

/** `neroland { }` in settings.gradle.kts. */
abstract class NerolandSettingsExtension @Inject constructor(objects: ObjectFactory) {
    /**
     * Stonecutter's reset point for commits / default checkout: the mod's main target. Defaults to the newest line in
     * `mc_versions`; the older lines are the backports. Set it only while a repo is still being switched over.
     */
    val vcsVersion: Property<String> = objects.property(String::class.java)

    companion object {
        /** The newest Minecraft line in a comma-separated `mc_versions` list (26.4 > 26.3 > 1.21.11 > 1.21.8). */
        fun newestLine(mcVersions: String): String =
            mcVersions.split(',').map { it.trim() }.filter { it.isNotEmpty() }.maxWithOrNull(::compareLines)
                ?: error("mc_versions is empty")

        /** Numeric, part-by-part comparison of two Minecraft line names; a missing part counts as 0. */
        fun compareLines(a: String, b: String): Int {
            val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
            val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(pa.size, pb.size)) {
                val c = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
                if (c != 0) return c
            }
            return 0
        }
    }
}

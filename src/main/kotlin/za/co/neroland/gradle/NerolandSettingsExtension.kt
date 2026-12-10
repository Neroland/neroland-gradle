package za.co.neroland.gradle

import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import javax.inject.Inject

/** `neroland { }` in settings.gradle.kts. */
abstract class NerolandSettingsExtension @Inject constructor(objects: ObjectFactory) {
    /**
     * Stonecutter's reset point for commits / default checkout. The settings plugin gives it its value when it is
     * applied: the `neroland.vcsVersion` Gradle property, else 26.2 when `mc_versions` has it, else the last entry
     * of `mc_versions`. Set the Gradle property to choose another line.
     */
    val vcsVersion: Property<String> = objects.property(String::class.java)
}

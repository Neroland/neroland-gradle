package za.co.neroland.gradle

import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import javax.inject.Inject

/** `neroland { }` in settings.gradle.kts. */
abstract class NerolandSettingsExtension @Inject constructor(objects: ObjectFactory) {
    /** Stonecutter's reset point for commits / default checkout. */
    val vcsVersion: Property<String> = objects.property(String::class.java).convention("26.2")
}

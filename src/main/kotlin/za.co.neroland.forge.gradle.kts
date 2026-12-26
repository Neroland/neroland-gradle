import net.minecraftforge.gradle.ForgeGradleExtension
import net.minecraftforge.gradle.MinecraftExtensionForProject
import net.minecraftforge.gradle.SlimeLauncherOptions
import net.minecraftforge.jarjar.gradle.JarJarExtension
import net.minecraftforge.renamer.gradle.RenamerExtension
import za.co.neroland.gradle.RecipeViewers
import za.co.neroland.gradle.mainSourceSet
import za.co.neroland.gradle.neroland
import za.co.neroland.gradle.nerolandCoreNotation
import za.co.neroland.gradle.nerolandEcjCheck
import za.co.neroland.gradle.CentralMirror
import za.co.neroland.gradle.nerolandMavenCentral
import za.co.neroland.gradle.nerolandModMetadata
import za.co.neroland.gradle.nerolandNodeSetup
import za.co.neroland.gradle.nerolandPublishing
import za.co.neroland.gradle.nerolandTests
import za.co.neroland.gradle.nerolandWikiResources
import java.util.concurrent.Callable

// za.co.neroland.forge: a MinecraftForge node (:forge:<mc>) on ForgeGradle 7. Applied in forge/build.gradle.kts,
// which runs for every Forge node; anything the mod adds there runs after this.

pluginManager.apply("net.minecraftforge.gradle")
pluginManager.apply("net.minecraftforge.jarjar")
pluginManager.apply("eclipse")

val node = nerolandNodeSetup("forge")
val mc = node.mc
val settings = neroland
val minecraft = extensions.getByType<MinecraftExtensionForProject>()
val fg = extensions.getByType<ForgeGradleExtension>()
val legacyForge = node.eval("<1.20.5")
if (legacyForge) {
    pluginManager.apply("net.minecraftforge.renamer")
}
val forgeVersion = node.prop("forge_version_$mc")
        ?: throw GradleException("Missing forge_version_$mc in gradle.properties")
val forgeBuild = forgeVersion.split("-", limit = 2)[1]
val forgeMajor = forgeBuild.split('.')[0]
val viewers = RecipeViewers(project, "neoforge")

nerolandPublishing("jar")

// Forge's Jar-in-Jar task for embedded Sentry, mirroring Fabric include and NeoForge JarJar.
extensions.getByType<JarJarExtension>().register()
if (settings.forgeJarJarMetadataSplit) {
    // Keep the JarJar metadata out of the plain jar: it is the Maven artifact other Nero mods compile and dev-run
    // against and never carries the nested Sentry jar, and metadata without the nested jar makes Forge's JarJar
    // selector abort every dev run that has it on the classpath. The jarJar ("-all") jar gets the metadata directly.
    tasks.named<Jar>("jar") {
        eachFile {
            if (relativePath.pathString.startsWith("META-INF/jarjar/")) {
                exclude()
            }
        }
        includeEmptyDirs = false
    }
    tasks.named<Jar>("jarJar") {
        // Resolved lazily: the plugin registers jarJarMetadata after this configures jarJar.
        from(Callable { tasks.findByName("jarJarMetadata") ?: emptyList<Any>() }) {
            into("META-INF/jarjar")
            duplicatesStrategy = DuplicatesStrategy.EXCLUDE
        }
    }
}

// Forge 26's ModLauncher builds a JPMS layer from the dev runtime classpath. If classes and processed resources are
// separate entries, the classes can be seen as module "main" while mods.toml names the resources entry after the
// mod, producing split-package startup failures.
mainSourceSet.output.setResourcesDir(mainSourceSet.java.classesDirectory.get().asFile)

nerolandTests(inheritMainClasspath = true)

@Suppress("UNCHECKED_CAST")
val forgeRuns = minecraft.runs as NamedDomainObjectContainer<SlimeLauncherOptions>
forgeRuns.configureEach {
    workingDir.set(layout.projectDirectory.dir("runs/client"))
    systemProperty("eventbus.api.strictRuntimeChecks", "true")
    systemProperty("forge.enabledGameTestNamespaces", settings.modId)
    if (project.hasProperty("${settings.modId}Debug")) {
        jvmArgs("-agentlib:jdwp=transport=dt_socket,server=y,suspend=y,address=*:5005")
    }
    // A dev run loads the mod from its class folder, which has no manifest to name the mixin configs (see the jar
    // block below), so Mixin is told about them directly. Same versions as there.
    if (node.eval(">=1.21")) {
        settings.mixinConfigs.forEach { args("--mixin.config", it) }
    }
}
forgeRuns.register("client")
forgeRuns.register("server") {
    workingDir.set(layout.projectDirectory.dir("runs/server"))
    args("--nogui")
}

repositories {
    minecraft.mavenizer(this)
    maven(fg.forgeMaven)
    maven(fg.minecraftLibsMaven)
    nerolandMavenCentral(providers) // Google's Central mirror (unless neroland.centralMirror=false), then Central
    if (settings.recipeViewers) {
        maven {
            name = "BlameJared"
            url = uri("https://maven.blamejared.com/")
            content { excludeGroupByRegex(CentralMirror.NERO_GROUP) }
        }
    }
}

dependencies {
    "implementation"(minecraft.dependency("net.minecraftforge:forge:$forgeVersion"))
    if (legacyForge) {
        "annotationProcessor"("org.spongepowered:mixin:0.8.7:processor")
    }
    // EventBus 7's compile-time validator; Forge before 1.21.6 ships EventBus 6, which it cannot validate.
    if (node.eval(">=1.21.6")) {
        "annotationProcessor"("net.minecraftforge:eventbus-validator:7.0.7")
    }

    nerolandCoreNotation()?.let {
        // Neroland Core: a required mod of its own, never jar-in-jar; it loads before this mod.
        "implementation"(it)
    }

    // One Sentry version for compiling and for the bundled jar.
    "implementation"("io.sentry:sentry:${settings.sentryVersion}")
    "jarJar"("io.sentry:sentry:${settings.sentryVersion}")

    // JEI common API only; Forge loader artifacts are not published on every pinned JEI line.
    viewers.jeiVersion?.let { "compileOnly"("mezz.jei:jei-$mc-common-api:$it") }
    // EMI: compile-only against the NeoForge jar's loader-agnostic dev.emi.emi.api classes (no Forge build exists);
    // nothing EMI-related loads on Forge.
    viewers.emiFile?.let { "compileOnly"("${viewers.emiPort}:$it") }
    viewers.emiVersion?.let { "compileOnly"("dev.emi:emi-neoforge:$it:api") }
}

if (legacyForge) {
    val renamer = extensions.getByType<RenamerExtension>()
    renamer.mappings.from(minecraft.dependency.toSrgFile)
    // A mod without mixins gets no refmap and no MixinConfigs manifest entry.
    if (settings.mixinConfigs.isNotEmpty()) {
        renamer.enableMixinRefmaps {
            settings.mixinConfigs.forEach { config(it) }
            refMap.set("${settings.modId}.refmap.json")
        }
        tasks.named<Jar>("jar") {
            manifest.attributes(mapOf("MixinConfigs" to settings.mixinConfigs.joinToString(",")))
        }
    }
    val bundled = tasks.named<Jar>("jarJar") {
        archiveClassifier.set("dev-all")
    }
    renamer.classes("renameReleaseJar", bundled) {
        if (settings.mixinConfigs.isNotEmpty()) mappings(renamer.mixin.generatedMappings)
        archiveClassifier.set("all")
    }
    tasks.named("assemble") { dependsOn("renameReleaseJar") }
}

// MinecraftForge reads mixin configs only from the jar manifest's MixinConfigs attribute; the [[mixins]] tables in
// mods.toml are NeoForge's and Forge ignores them. Below 1.20.5 the renamer block above writes the attribute (with the
// refmap). From 1.21 Forge runs on official names, so the configs need no refmap, only the attribute, on the plain jar
// and on the jarJar ("-all") release jar alike. 1.20.6 is left out: its Mixin 0.8.5 has no JAVA_21 compatibility
// level, and a required config it rejects would stop the game from starting.
if (settings.mixinConfigs.isNotEmpty() && node.eval(">=1.21")) {
    listOf("jar", "jarJar").forEach { name ->
        tasks.named<Jar>(name) {
            manifest.attributes(mapOf("MixinConfigs" to settings.mixinConfigs.joinToString(",")))
        }
    }
}

// mods.toml. The forge dependency is floored at the compiled build (`forge_version_range`): Forge adds API inside a
// major, so "any 54.x" let an early 54.x crash at mod construction. loaderVersion (javafml) stays at the major.
nerolandModMetadata(mapOf(
    "forge_loader_version_range" to "[$forgeMajor,)",
    "forge_version_range" to "[$forgeBuild,)",
    "minecraft_version_range" to "[${node.mcFloor},${node.mcCeiling})",
))
nerolandWikiResources()

// Pre-create run directories so the IDE debug-terminal cwd exists before first launch.
val createForgeRunDirs = tasks.register("createForgeRunDirs") {
    description = "Pre-create Forge run directories so the IDE debug-terminal cwd exists before first launch."
    doLast {
        file("runs/client").mkdirs()
        file("runs/server").mkdirs()
    }
}
tasks.matching { it.name == "configureLaunch" }.configureEach { dependsOn(createForgeRunDirs) }

nerolandEcjCheck()

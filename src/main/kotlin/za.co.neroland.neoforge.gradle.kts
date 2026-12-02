import net.neoforged.moddevgradle.dsl.NeoForgeExtension
import za.co.neroland.gradle.RecipeViewers
import za.co.neroland.gradle.mainSourceSet
import za.co.neroland.gradle.neroland
import za.co.neroland.gradle.nerolandCoreNotation
import za.co.neroland.gradle.nerolandEcjCheck
import za.co.neroland.gradle.nerolandModMetadata
import za.co.neroland.gradle.nerolandNodeSetup
import za.co.neroland.gradle.nerolandPublishing
import za.co.neroland.gradle.nerolandTests
import za.co.neroland.gradle.nerolandWikiResources
import za.co.neroland.gradle.testSourceSet

// za.co.neroland.neoforge: a NeoForge node (:neoforge:<mc>) on ModDevGradle. Applied in neoforge/build.gradle.kts,
// which runs for every NeoForge node; anything the mod adds there runs after this.

pluginManager.apply("net.neoforged.moddev")

val node = nerolandNodeSetup("neoforge")
val mc = node.mc
val neoVersion = node.prop("neo_version_$mc")
val viewers = RecipeViewers(project, "neoforge")
val settings = neroland
val debugJvm = project.hasProperty("${neroland.modId}Debug")

nerolandPublishing("jar")

repositories {
    mavenLocal() // resolves a self-built NeoForge (publishToMavenLocal) before its official release
}

// Plain-JVM unit tests (JUnit 5, no game bootstrap) from common/src/test/java. ModDevGradle exposes the modding
// classpath to the test source set through addModdingDependenciesTo (below).
val tests = nerolandTests(inheritMainClasspath = false)

dependencies {
    nerolandCoreNotation()?.let {
        // Neroland Core: a required mod of its own, never jar-in-jar; it loads before this mod.
        "implementation"(it)
    }

    // Sentry SDK embedded via NeoForge JarJar so players need no extra download (JarJar dedupes if another mod also
    // ships Sentry). Adds it to the compile classpath AND the mod jar.
    "jarJar"("implementation"("io.sentry:sentry:${settings.sentryVersion}")!!)

    // JEI: the API is compile-time; the full NeoForge artifact is runtime-only (dev) and never published.
    viewers.jeiVersion?.let { jei ->
        "compileOnly"("mezz.jei:jei-$mc-common-api:$jei")
        "compileOnly"("mezz.jei:jei-$mc-neoforge-api:$jei")
        "runtimeOnly"("mezz.jei:jei-$mc-neoforge:$jei")
    }
    // EMI ships one jar per loader with its API inside. The dev client loads it only with -PwithEmi.
    viewers.emiFile?.let { emi ->
        "compileOnly"("${viewers.emiPort}:$emi")
        if (project.hasProperty("withEmi")) {
            "runtimeOnly"("${viewers.emiPort}:$emi")
        }
    }
    viewers.emiVersion?.let { emi ->
        "compileOnly"("dev.emi:emi-neoforge:$emi:api")
        if (project.hasProperty("withEmi")) {
            "runtimeOnly"("dev.emi:emi-neoforge:$emi")
        }
    }
}

// neoforge.mods.toml. NeoForge 26.2 deprecated `logoFile` for `iconFile` (square) / `bannerFile`, and 26.1.x FML
// only understands `logoFile`, so `mod_logo_entry` picks the right key per cell. Below `legacyDependencyBelow`
// dependencies use `mandatory` and the mixin configs go in the jar manifest (`mod_mixin_entry` is empty); below
// 1.20.5 the file is mods.toml. Templates may use the tokens or plain `type = "required"` lines (rewritten there).
val legacyMetadata = node.eval("<" + settings.legacyDependencyBelow)
val legacyMixins = node.eval("<1.20.4")
val mcParts = mc.split('.').filter { it.isNotEmpty() }.map { it.toInt() }
val squareIconKey = mcParts[0] > 26 || (mcParts[0] == 26 && (mcParts.size < 2 || mcParts[1] >= 2))
val generateModMetadata = nerolandModMetadata(mapOf(
    "mod_logo_entry" to (if (squareIconKey) "iconFile" else "logoFile") + " = \"${settings.logoFile}\"",
    "mod_mixin_entry" to (if (legacyMixins) "" else settings.mixinConfigs.joinToString("\n") { "[[mixins]]\nconfig = \"$it\"" }),
    "required_dependency" to (if (legacyMetadata) "mandatory = true" else "type = \"required\""),
    "optional_dependency" to (if (legacyMetadata) "mandatory = false" else "type = \"optional\""),
    "minecraft_version_range" to "[${node.mcFloor},${node.mcCeiling})",
)) {
    if (node.eval("<1.20.5")) {
        filesMatching("META-INF/neoforge.mods.toml") {
            name = "mods.toml"
        }
    }
    if (legacyMetadata || legacyMixins) {
        val mixinLines = settings.mixinConfigs.map { "config = \"$it\"" }.toSet()
        filesMatching(listOf("META-INF/neoforge.mods.toml", "META-INF/mods.toml")) {
            filter { line: String ->
                var l = line
                if (legacyMetadata) {
                    l = l.replace("type = \"required\"", "mandatory = true").replace("type = \"optional\"", "mandatory = false")
                }
                if (legacyMixins && (l == "[[mixins]]" || l in mixinLines)) "" else l
            }
        }
    }
}
nerolandWikiResources()

if (legacyMixins) {
    tasks.named<Jar>("jar") {
        manifest.attributes(mapOf("MixinConfigs" to settings.mixinConfigs.joinToString(",")))
    }
}

// These NeoForge POMs predate the ModDevGradle variants. The original userdev jar supplies the game patches and the
// original POM supplies dependencies for the compile and test classpaths.
if (mc in listOf("1.20.2", "1.20.3", "1.20.5") && neoVersion != null) {
    val legacyNeoVersion = neoVersion
    dependencies.components.withModule("net.neoforged:neoforge") {
        val details = this
        if (details.id.version == legacyNeoVersion) {
            details.withVariant("sources") {
                withDependencies { clear() }
            }
            details.addVariant("legacyModDevBundle") {
                withCapabilities { addCapability("net.neoforged", "neoforge-moddev-bundle", legacyNeoVersion) }
                withFiles { addFile("neoforge-$legacyNeoVersion-userdev.jar") }
            }
            listOf("compile", "runtime").forEach { pomVariant ->
                details.addVariant("legacyModDev-$pomVariant", pomVariant) {
                    withCapabilities {
                        removeCapability("net.neoforged", "neoforge")
                        addCapability("net.neoforged", "neoforge-dependencies", legacyNeoVersion)
                    }
                    withFiles { removeAllFiles() }
                }
            }
        }
    }
}

configure<NeoForgeExtension> {
    // setVersion (NOT `version =`, which would set the Gradle project's version in Kotlin).
    setVersion(neoVersion)
    ideSyncTask(generateModMetadata)

    if (tests) {
        // Same (de-obfuscated) Minecraft + NeoForge classpath for the tests as for main.
        addModdingDependenciesTo(testSourceSet)
    }

    val at = rootProject.file("common/src/main/resources/META-INF/accesstransformer.cfg")
    if (at.exists() && settings.accessTransformer(mc)) {
        accessTransformers.from(at.absolutePath)
    }

    runs {
        register("client") {
            client()
            gameDirectory.set(file("runs/client"))
        }
        register("server") {
            server()
            gameDirectory.set(file("runs/server"))
        }
        configureEach {
            // Never write machine-specific IDE run configs; the committed relative .vscode configs are the source
            // of truth.
            disableIdeRun()
            // ModDevGradle run tasks ignore --debug-jvm, so `-P<modId>Debug` adds a JDWP agent on :5005 instead.
            if (debugJvm) {
                jvmArguments.add("-agentlib:jdwp=transport=dt_socket,server=y,suspend=y,address=*:5005")
            }
        }
    }

    mods {
        register(settings.modId) {
            sourceSet(mainSourceSet)
        }
    }
}

nerolandEcjCheck()

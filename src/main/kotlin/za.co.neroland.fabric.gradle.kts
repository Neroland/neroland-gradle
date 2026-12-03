import net.fabricmc.loom.api.LoomGradleExtensionAPI
import org.gradle.plugins.ide.eclipse.model.EclipseModel
import za.co.neroland.gradle.JeiFabric
import za.co.neroland.gradle.JeiFabricLayout
import za.co.neroland.gradle.RecipeViewers
import za.co.neroland.gradle.neroland
import za.co.neroland.gradle.nerolandCoreNotation
import za.co.neroland.gradle.nerolandEcjCheck
import za.co.neroland.gradle.nerolandModMetadata
import za.co.neroland.gradle.nerolandNodeSetup
import za.co.neroland.gradle.nerolandPublishing
import za.co.neroland.gradle.nerolandTests
import za.co.neroland.gradle.nerolandWikiResources
import za.co.neroland.gradle.rootProp

// za.co.neroland.fabric: a Fabric node (:fabric:<mc>) on Fabric Loom. Two Loom flavours from the same plugin jar:
// `fabric-loom` for de-obfuscated 26.x (no mappings, no remap) and `fabric-loom-remap` for obfuscated lines (Mojang
// mappings + remapJar to intermediary). Applied in fabric/build.gradle.kts; the mod's additions run after this.

pluginManager.apply("eclipse") // eclipse.synchronizationTasks (VS Code / Buildship import hook)

val node = nerolandNodeSetup("fabric")
val mc = node.mc
val obfuscated = node.obfuscated
pluginManager.apply(if (obfuscated) "net.fabricmc.fabric-loom-remap" else "net.fabricmc.fabric-loom")
val loom = extensions.getByType<LoomGradleExtensionAPI>()
val eclipseModel = extensions.getByType<EclipseModel>()
val settings = neroland
val modId = settings.modId
val fabricApi = node.prop("fabric_api_version_$mc")
val viewers = RecipeViewers(project, "fabric")
val branchDir = project.parent!!.projectDir

// Publish the standard `jar` on de-obfuscated 26.x (a valid consumable mod jar in dev; the nested Sentry jar is only
// in remapJar and unneeded there); obfuscated consumers remap with modImplementation, so they get the remapJar.
nerolandPublishing(if (obfuscated) "remapJar" else "jar")

nerolandTests(inheritMainClasspath = true)

dependencies {
    "minecraft"("com.mojang:minecraft:$mc")
    val modConf = if (obfuscated) "modImplementation" else "implementation"
    if (obfuscated) {
        // Obfuscated lines: Mojang's official names, remapped to intermediary on jar.
        "mappings"(loom.officialMojangMappings())
    }
    // De-obfuscated 26.x has no `mappings` and no mod* configurations (Loom 1.17+): plain implementation.
    modConf("net.fabricmc:fabric-loader:${rootProp("fabric_loader_version")}")
    if (fabricApi != null) {
        modConf("net.fabricmc.fabric-api:fabric-api:$fabricApi")
    }
    nerolandCoreNotation()?.let {
        // Neroland Core: a required mod of its own (never `include`d); it loads before this mod.
        modConf(it)
    }

    // Sentry SDK: compile against it + embed it as a jar-in-jar (counterpart to NeoForge JarJar).
    "implementation"("io.sentry:sentry:${settings.sentryVersion}")
    "include"("io.sentry:sentry:${settings.sentryVersion}")

    // JEI: compile-time API only, the mod is runtime-only (dev). On obfuscated lines JEI's Fabric artifacts are
    // intermediary-named and go through Loom's remap. Which artifacts exist differs per line and JEI version
    // (JeiFabric): lines without the intermediary common API compile against the Mojang-named one, lines without
    // Fabric jars get the common API only, and lines with no JEI at all get nothing. `jei_fabric_<mc>=false` still
    // forces the common API only.
    viewers.jeiVersion?.let { jei ->
        val layout = if (obfuscated) {
            JeiFabric.layout(mc, jei, fabricOptOut = node.prop("jei_fabric_$mc") == "false")
        } else {
            null
        }
        when (layout) {
            JeiFabricLayout.INTERMEDIARY_API -> {
                "modCompileOnly"("mezz.jei:jei-$mc-common-api-intermediary:$jei")
                "modCompileOnly"("mezz.jei:jei-$mc-fabric-api:$jei")
                "modRuntimeOnly"("mezz.jei:jei-$mc-fabric:$jei")
            }
            JeiFabricLayout.MOJMAP_API -> {
                // The Fabric jars' POMs name Mojang-named modules; the runtime jar already contains all of JEI.
                "compileOnly"("mezz.jei:jei-$mc-common-api:$jei")
                "modCompileOnly"("mezz.jei:jei-$mc-fabric-api:$jei") { isTransitive = false }
                "modRuntimeOnly"("mezz.jei:jei-$mc-fabric:$jei") { isTransitive = false }
            }
            JeiFabricLayout.COMMON_API_ONLY -> {
                if (node.prop("jei_fabric_$mc") != "false") {
                    project.logger.info(
                        "JEI $jei has no Fabric build for Minecraft $mc: :fabric:$mc compiles against the common API only.",
                    )
                }
                "compileOnly"("mezz.jei:jei-$mc-common-api:$jei")
            }
            JeiFabricLayout.NONE -> project.logger.lifecycle(
                "JEI publishes no artifacts for Minecraft $mc: :fabric:$mc skips JEI (jei_version_$mc=$jei is ignored).",
            )
            null -> {
                "compileOnly"("mezz.jei:jei-$mc-common-api:$jei")
                "compileOnly"("mezz.jei:jei-$mc-fabric-api:$jei")
                "runtimeOnly"("mezz.jei:jei-$mc-fabric:$jei")
            }
        }
    }
    // EMI ships one jar per loader with its API inside. The dev client loads it only with -PwithEmi.
    viewers.emiFile?.let { emi ->
        "compileOnly"("${viewers.emiPort}:$emi")
        if (project.hasProperty("withEmi")) {
            "runtimeOnly"("${viewers.emiPort}:$emi")
        }
    }
    viewers.emiVersion?.let { emi ->
        "modCompileOnly"("dev.emi:emi-fabric:$emi:api")
        if (project.hasProperty("withEmi")) {
            "modRuntimeOnly"("dev.emi:emi-fabric:$emi")
        }
    }
}

// fabric.mod.json. `minecraft_requirement` is the whole range; `minecraft_version` + `minecraft_version_ceiling` are
// its two ends for templates that spell it out. `java_version` is this node's Java release.
val generateModMetadata = nerolandModMetadata(mapOf(
    "fabric_loader_version" to rootProp("fabric_loader_version"),
    "minecraft_version" to node.mcFloor,
    "minecraft_version_ceiling" to node.mcCeiling,
    "minecraft_requirement" to ">=${node.mcFloor} <${node.mcCeiling}",
    "java_version" to node.javaRelease,
))
eclipseModel.synchronizationTasks(generateModMetadata)
nerolandWikiResources()?.let { eclipseModel.synchronizationTasks(it) }

// The access widener's namespace differs by era: 26.x is `official` (de-obfuscated), obfuscated lines are `named`
// (Mojang mappings, remapped in remapJar). Their file comes from fabric/src/main/accesswidener/ and is swapped into
// the jar under the name fabric.mod.json declares.
val awName = "$modId.accesswidener"
val awFile = if (obfuscated) file("$branchDir/src/main/accesswidener/${settings.fabricLegacyAccessWidener(mc)}")
        else file("$branchDir/src/main/resources/$awName")
if (obfuscated) {
    tasks.named<ProcessResources>("processResources") {
        exclude(awName)
        from(awFile) { rename { awName } }
    }
}

loom.apply {
    if (awFile.exists()) {
        accessWidenerPath.set(awFile)
    }
    runs {
        maybeCreate("client").apply {
            client()
            // Never let Loom write Eclipse *.launch files: they embed absolute machine paths.
            ideConfigGenerated(false)
            runDir("runs/client")
        }
        maybeCreate("server").apply {
            server()
            ideConfigGenerated(false)
            runDir("runs/server")
        }
    }
}

// Loom creates each run's runDir lazily, but VS Code opens the debug terminal there before the program starts.
val createFabricRunDirs = tasks.register("createFabricRunDirs") {
    description = "Pre-create Loom run directories so the IDE debug-terminal cwd exists before first launch."
    doLast {
        file("runs/client").mkdirs()
        file("runs/server").mkdirs()
    }
}
eclipseModel.synchronizationTasks(createFabricRunDirs)
tasks.matching { it.name == "configureLaunch" }.configureEach { dependsOn(createFabricRunDirs) }

nerolandEcjCheck()

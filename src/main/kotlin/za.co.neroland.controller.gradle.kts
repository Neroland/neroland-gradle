import dev.kikugie.stonecutter.build.StonecutterBuildExtension
import org.gradle.api.artifacts.repositories.MavenArtifactRepository
import org.gradle.authentication.http.BasicAuthentication
import org.gradle.plugins.ide.eclipse.model.Classpath
import org.gradle.plugins.ide.eclipse.model.EclipseModel
import org.gradle.plugins.ide.eclipse.model.SourceFolder
import za.co.neroland.gradle.LegacyRename
import za.co.neroland.gradle.NerolandExtension
import za.co.neroland.gradle.argList
import za.co.neroland.gradle.findPython
import za.co.neroland.gradle.pyenvRoot
import za.co.neroland.gradle.pythonCandidates
import za.co.neroland.gradle.runPythonTool
import za.co.neroland.gradle.writeLegacyAdvancements
import za.co.neroland.gradle.writeLegacyItemModels
import za.co.neroland.gradle.writeLegacyPackMeta
import za.co.neroland.gradle.writeLegacyRecipes
import za.co.neroland.gradle.legacyMatchTool
import za.co.neroland.gradle.CentralMirror
import za.co.neroland.gradle.nerolandMavenCentral
import za.co.neroland.gradle.relPath
import java.io.File
import java.util.Properties
import java.util.regex.Pattern

// =====================================================================================================
// za.co.neroland.controller: applied in each mod's stonecutter.gradle.kts (the root project's build script;
// Stonecutter repoints rootProject.buildFileName there). That script keeps its own
// `stonecutter active "<v>"` line, because Stonecutter rewrites it in place on a version switch.
//
// Holds the shared config of every loader node: group/version, Java release per Minecraft line, repositories,
// the shared-common source roots, Stonecutter processing of common/ (+ legacy renames), resource overlays,
// legacy datapack rewrites, the static Eclipse projects, and the python helper tasks.
//
// Per-mod settings live in `neroland { }` (NerolandExtension). Settings-dependent wiring runs once the root
// script has been evaluated (before any node is), so the block may sit anywhere in stonecutter.gradle.kts.
// =====================================================================================================

pluginManager.apply("dev.kikugie.stonecutter")

val neroland = extensions.create("neroland", NerolandExtension::class.java, project)

allprojects {
    group = rootProject.property("mod_group_id")!!
    version = rootProject.property("mod_version")!!
}

fun applyRenames(text: String, renames: List<LegacyRename>): String =
    renames.fold(text) { t, r -> Pattern.compile(r.from).matcher(t).replaceAll(r.to) }

fun renamesKey(renames: List<LegacyRename>): String = renames.joinToString("|") { "${it.from}->${it.to}" }

// Shared common source, pulled into every loader node (single copy -> no drift). Machine-independent paths
// resolved from rootProject.projectDir; the loader conventions read them as rootProject.extra["commonJava"/...].
val commonJava = "${rootProject.projectDir}/common/src/main/java"
val commonResources = "${rootProject.projectDir}/common/src/main/resources"
extra["commonJava"] = commonJava
extra["commonResources"] = commonResources

// Things every subproject needs at once (a repo's own subprojects { } block may rely on them).
subprojects {
    apply(plugin = "java")

    // Minecraft 1.20-1.20.4 runs on Java 17, 1.20.5-1.21.x on Java 21, 26.x on Java 25. A node's project name IS
    // its MC version.
    val javaRelease = if (name in listOf("1.20", "1.20.1", "1.20.2", "1.20.3", "1.20.4"))
        17 else (if (name.startsWith("1.")) 21 else 25)
    extra["javaRelease"] = javaRelease

    configure<JavaPluginExtension> {
        toolchain.languageVersion = JavaLanguageVersion.of(javaRelease)
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release = javaRelease
    }
}

afterEvaluate {
    subprojects { configureFromSettings() }
    registerPythonTasks()
}

fun Project.configureFromSettings() {
    val javaRelease = extra["javaRelease"] as Int
    val isForgeBranch = parent?.name == "forge"

    // Loom declares Central on its own, without a content filter, so every Fabric node asked it for Fabric's own
    // artifacts and for what Loom keeps on disk. Central answers a matrix of those with 429, which fails the cell.
    // So the filters go on every repository of the project, whichever plugin added it.
    repositories.withType<MavenArtifactRepository>().configureEach {
        if (CentralMirror.isCentral(this)) {
            CentralMirror.skipOnCentral(this)
        }
        if (url.scheme != "file") {
            CentralMirror.skipLocalGroups(this)
        }
    }

    repositories {
        if (neroland.useMavenLocalFirst()) {
            mavenLocal() // Neroland Core / sibling jars published locally (publishToMavenLocal)
        }
        // Neroland Core and sibling mods from GitHub Packages: resolves in CI and on fresh clones, where mavenLocal
        // is empty. Auth: gpr.user/gpr.key, else GITHUB_ACTOR/GITHUB_TOKEN; skipped without credentials.
        val gprUser = providers.gradleProperty("gpr.user").orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
        val gprKey = providers.gradleProperty("gpr.key").orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
        val packages = neroland.siblings.toMutableList()
        if (neroland.dependsOnCore && packages.none { it.id == "nerolandcore" }) {
            packages.add(0, za.co.neroland.gradle.Sibling("nerolandcore", "neroland-core", "za.co.neroland.nerolandcore"))
        }
        if (gprUser != null && gprKey != null) {
            packages.forEach { s ->
                val repoUrl = uri("https://maven.pkg.github.com/Neroland/${s.repo}")
                val repoName = s.id.replaceFirstChar { it.uppercase() } + "GitHubPackages"
                // ForgeGradle forwards Maven repository URLs to Mavenizer without credentials or content filters.
                // The sibling publications are dependency-free jars at Maven-layout paths, so Forge nodes use ivy.
                if (isForgeBranch) {
                    ivy {
                        name = repoName
                        url = repoUrl
                        credentials { username = gprUser; password = gprKey }
                        authentication { create<BasicAuthentication>("basic") }
                        content { includeGroup(s.group) }
                        patternLayout {
                            setM2compatible(true)
                            artifact("[organisation]/[module]/[revision]/[artifact]-[revision](-[classifier]).[ext]")
                        }
                        metadataSources { artifact() }
                    }
                } else {
                    maven {
                        name = repoName
                        url = repoUrl
                        credentials { username = gprUser; password = gprKey }
                        authentication { create<BasicAuthentication>("basic") }
                        content { includeGroup(s.group) }
                    }
                }
            }
        }
        // Maven Central through Google's mirror first (Central answers matrix builds with 429), Central as fallback.
        nerolandMavenCentral(providers)
        // Neroland artifacts never come from the loader mavens either: asking them only adds requests that can fail.
        maven("https://maven.fabricmc.net/") { content { excludeGroupByRegex(CentralMirror.NERO_GROUP) } }
        maven("https://maven.neoforged.net/releases/") { content { excludeGroupByRegex(CentralMirror.NERO_GROUP) } }
        maven("https://maven.minecraftforge.net/") { content { excludeGroupByRegex(CentralMirror.NERO_GROUP) } }
        if (neroland.recipeViewers) {
            maven {
                name = "BlameJared" // JEI
                url = uri("https://maven.blamejared.com/")
                content { excludeGroupByRegex(CentralMirror.NERO_GROUP) }
            }
        }
        if (neroland.terraformersMaven) {
            // Official EMI (dev.emi) for lines the unofficial 26.x port does not cover.
            maven {
                name = "TerraformersMC"
                url = uri("https://maven.terraformersmc.com/releases/")
                content { includeGroup("dev.emi") }
            }
        }
        if (neroland.recipeViewers) {
            // CurseMaven: EMI Unofficial Port. Restricted to its group so nothing else resolves here.
            maven {
                name = "CurseMaven"
                url = uri("https://cursemaven.com")
                content { includeGroup("curse.maven") }
            }
        }
    }

    // Static Eclipse projects and the per-node processing apply to the version NODES (:fabric:26.2, ...) only,
    // not the branch containers (:fabric, :neoforge, :forge).
    val isNode = parent?.parent != null
    if (!isNode) {
        return
    }

    // Stonecutter only preprocesses a node's own src/ tree; the shared common/ source is spliced in raw. Route it
    // through Stonecutter's process() API for every NON-active node (build/generated/stonecutter-common/java), and
    // apply the legacy renames to it and to Stonecutter's own generated loader source. The active node keeps the
    // raw folder, so the IDE still edits the real files. Keep common/ in the vcsVersion state.
    afterEvaluate {
        val node = this
        val sc = node.extensions.findByName("stonecutter") as StonecutterBuildExtension?
        if (sc == null || sc.current.isActive) {
            return@afterEvaluate
        }
        val raw = File(commonJava).canonicalFile
        val outRel = "build/generated/stonecutter-common/java"
        val outDir = node.file(outRel)
        val renames = neroland.legacyRenames.filter { sc.eval(sc.current.version, "<" + it.below) }
        val processTree = { srcRoot: File, dstRel: String ->
            val dstRoot = node.file(dstRel)
            node.delete(dstRoot)
            srcRoot.walkTopDown().filter { it.isFile }.forEach { f ->
                val rel = relPath(srcRoot, f)
                val dst = File(dstRoot, rel)
                if (f.name.endsWith(".java") && f.readText(Charsets.UTF_8).contains("//?")) {
                    sc.process(f, "$dstRel/$rel")
                } else {
                    dst.parentFile.mkdirs()
                    dst.writeBytes(f.readBytes())
                }
                if (f.name.endsWith(".java") && renames.isNotEmpty()) {
                    dst.writeText(applyRenames(dst.readText(Charsets.UTF_8), renames), Charsets.UTF_8)
                }
            }
        }
        val processCommon = node.tasks.register("stonecutterProcessCommon") {
            group = "stonecutter"
            description = "Preprocesses the shared common/ Java source for this Minecraft version."
            inputs.dir(raw)
            inputs.property("mc", sc.current.version)
            inputs.property("renames", renamesKey(renames))
            outputs.dir(outDir)
            doLast {
                processTree(raw, outRel)
            }
        }
        val scGen = node.tasks.findByName("stonecutterGenerate")
        if (scGen != null && renames.isNotEmpty()) {
            scGen.inputs.property("legacyRenames", renamesKey(renames))
            scGen.doLast {
                scGen.outputs.files.forEach { root ->
                    if (!root.exists()) {
                        return@forEach
                    }
                    root.walkTopDown().filter { it.isFile && it.name.endsWith(".java") }.forEach { f ->
                        val text = f.readText(Charsets.UTF_8)
                        val out = applyRenames(text, renames)
                        if (out != text) {
                            f.writeText(out, Charsets.UTF_8)
                        }
                    }
                }
            }
        }
        // Re-setting srcDirs resolves every entry to a plain File, which would drop Stonecutter's own task dependency
        // on its generated sources, so re-attach it to the untouched entries.
        val nodeSourceSets = node.the<SourceSetContainer>()
        val javaSrc = nodeSourceSets["main"].java
        javaSrc.setSrcDirs(javaSrc.srcDirs.map {
            if (it.canonicalFile == raw) {
                node.files(outDir).builtBy(processCommon)
            } else if (scGen != null) {
                node.files(it).builtBy(scGen)
            } else {
                it
            }
        })
        // The shared unit tests (common/src/test/java) are written against the same source state.
        val rawTest = File("${rootProject.projectDir}/common/src/test/java").canonicalFile
        val testSet = nodeSourceSets.findByName("test")
        if (testSet != null && rawTest.isDirectory && testSet.java.srcDirs.any { it.canonicalFile == rawTest }) {
            val testOutRel = "build/generated/stonecutter-common/test-java"
            val processCommonTest = node.tasks.register("stonecutterProcessCommonTest") {
                group = "stonecutter"
                description = "Preprocesses the shared common/ unit-test source for this Minecraft version."
                inputs.dir(rawTest)
                inputs.property("mc", sc.current.version)
                inputs.property("renames", renamesKey(renames))
                outputs.dir(node.file(testOutRel))
                doLast {
                    processTree(rawTest, testOutRel)
                }
            }
            val scGenerateTest = node.tasks.findByName("stonecutterGenerateTest")
            testSet.java.setSrcDirs(testSet.java.srcDirs.map {
                if (it.canonicalFile == rawTest) {
                    node.files(node.file(testOutRel)).builtBy(processCommonTest)
                } else if (scGenerateTest != null) {
                    node.files(it).builtBy(scGenerateTest)
                } else {
                    it
                }
            })
        }
    }

    // Version-specific resource overlays: common/src/main/resources-<mc> is merged OVER the shared resources for
    // every node whose Minecraft version is >= <mc> (later overlays win). Only the overlays are staged and ADDED as
    // an extra srcDir; srcDirs are never rebuilt (that would drop generateModMetadata as a producer).
    afterEvaluate {
        val node = this
        val sc = node.extensions.findByName("stonecutter") as StonecutterBuildExtension?
                ?: return@afterEvaluate
        val base = File(commonResources).canonicalFile
        val verOf = { d: File -> d.name.substring("resources-".length) }
        val overlays = (base.parentFile.listFiles() ?: emptyArray()).filter {
            it.isDirectory && it.name.startsWith("resources-") && sc.eval(sc.current.version, ">=" + verOf(it))
        }.sortedWith { a, b ->
            val x = verOf(a).split('.').filter { it.isNotEmpty() }.map { it.toInt() }
            val y = verOf(b).split('.').filter { it.isNotEmpty() }.map { it.toInt() }
            val n = maxOf(x.size, y.size)
            var result = 0
            for (i in 0 until n) {
                val c = (if (i < x.size) x[i] else 0).compareTo(if (i < y.size) y[i] else 0)
                if (c != 0) {
                    result = c
                    break
                }
            }
            result
        }
        if (overlays.isEmpty()) {
            return@afterEvaluate
        }
        val outDir = node.file("build/generated/stonecutter-common/resources")
        val mergeResources = node.tasks.register<Sync>("mergeCommonResources") {
            group = "stonecutter"
            description = "Stages the version-specific common/src/main/resources-<mc> overlays."
            duplicatesStrategy = DuplicatesStrategy.INCLUDE // later overlays win over earlier ones
            overlays.forEach { from(it) }
            into(outDir)
        }
        node.the<SourceSetContainer>()["main"].resources.srcDir(node.files(outDir).builtBy(mergeResources))
        node.tasks.named<ProcessResources>("processResources") {
            duplicatesStrategy = DuplicatesStrategy.INCLUDE
        }
    }

    // Recipe ingredients: 1.21.2 made a bare item id / "#tag" string a valid ingredient. For older nodes, rewrite
    // every data/*/recipe/*.json (and, below 1.20.5, results and recipe unlocks) at build time, overlaid last.
    afterEvaluate {
        val node = this
        val sc = node.extensions.findByName("stonecutter") as StonecutterBuildExtension?
        if (!neroland.legacyRecipes.enabled || sc == null || !sc.eval(sc.current.version, "<1.21.2")) {
            return@afterEvaluate
        }
        val base = File(commonResources).canonicalFile
        val legacyResult = sc.eval(sc.current.version, "<1.20.5")
        val outDir = node.file("build/generated/legacy-recipes")
        val spec = neroland.legacyRecipes
        val legacyRecipes = node.tasks.register("legacyRecipes") {
            group = "stonecutter"
            description = "Converts recipes and their unlocks for older Minecraft data formats."
            inputs.dir(base)
            inputs.property("legacyResult", legacyResult)
            inputs.property("unlocks", spec.unlocks)
            inputs.property("ingredientKeys", spec.ingredientKeys.toList())
            outputs.dir(outDir)
            doLast {
                node.delete(outDir)
                writeLegacyRecipes(base, outDir, legacyResult, spec)
            }
        }
        node.the<SourceSetContainer>()["main"].resources.srcDir(node.files(outDir).builtBy(legacyRecipes))
        node.tasks.named<ProcessResources>("processResources") {
            duplicatesStrategy = DuplicatesStrategy.INCLUDE
        }
    }

    // Advancement tab backgrounds: from 1.21.5 display.background is a texture asset id; before it, the full texture
    // path. Rewritten for older nodes when the mod opts in (a full path on 1.21.5+ renders a missing texture).
    if (neroland.legacyAdvancementBackgrounds) {
        afterEvaluate {
            val node = this
            val sc = node.extensions.findByName("stonecutter") as StonecutterBuildExtension?
            if (sc == null || !sc.eval(sc.current.version, "<1.21.5")) {
                return@afterEvaluate
            }
            val base = File(commonResources).canonicalFile
            val outDir = node.file("build/generated/legacy-advancements")
            val legacyAdvancements = node.tasks.register("legacyAdvancements") {
                group = "stonecutter"
                description = "Rewrites advancement background asset ids to the pre-1.21.5 full texture path."
                inputs.dir(base)
                outputs.dir(outDir)
                doLast {
                    node.delete(outDir)
                    writeLegacyAdvancements(base, outDir)
                }
            }
            node.the<SourceSetContainer>()["main"].resources.srcDir(node.files(outDir).builtBy(legacyAdvancements))
            node.tasks.named<ProcessResources>("processResources") {
                duplicatesStrategy = DuplicatesStrategy.INCLUDE
            }
        }
    }

    // Below 1.21.4 there are no `items/` definitions: an item without a `models/item/<id>.json` shows as missing.
    if (name.startsWith("1.20") || name in setOf("1.21", "1.21.1", "1.21.2", "1.21.3")) {
        val modId = neroland.modId
        if (neroland.legacyItemModels) {
            val assets = File(commonResources, "assets/$modId")
            val out = layout.buildDirectory.dir("generated/legacy-item-models")
            val legacyItemModels = tasks.register("legacyItemModels") {
                inputs.dir(assets)
                outputs.dir(out)
                doLast {
                    val destination = out.get().asFile
                    project.delete(destination)
                    writeLegacyItemModels(assets, destination, modId)
                }
            }
            the<SourceSetContainer>()["main"].resources.srcDir(files(out).builtBy(legacyItemModels))
        }
    }

    // 1.20.x resource shapes: pack.mcmeta format, plural datapack folders, Java 17 mixin compatibility, the Forge
    // refmap and loot match_tool predicates.
    if (name == "1.20" || name.startsWith("1.20.")) {
        val packFormats = mapOf(
                "1.20" to listOf(15, 15), "1.20.1" to listOf(15, 15), "1.20.2" to listOf(18, 18),
                "1.20.3" to listOf(22, 26), "1.20.4" to listOf(22, 26), "1.20.5" to listOf(32, 41), "1.20.6" to listOf(32, 41)
        ).getValue(name)
        val modId = neroland.modId
        val mixinConfigs = neroland.mixinConfigs
        val lootMatchTool = neroland.legacyLootMatchTool && javaRelease == 17
        tasks.named<ProcessResources>("processResources") {
            val pr = this
            inputs.property("packFormats", packFormats)
            if (javaRelease == 17) {
                filesMatching("**/*.mixins.json") {
                    filter { line: String -> line.replace("JAVA_21", "JAVA_17") }
                }
                if (isForgeBranch && mixinConfigs.isNotEmpty()) {
                    filesMatching(mixinConfigs) {
                        filter { line: String -> line.replace("\"minVersion\": \"0.8\",", "\"minVersion\": \"0.8\",\n  \"refmap\": \"$modId.refmap.json\",") }
                    }
                }
            }
            eachFile {
                path = path.replaceFirst(Regex("""^(data/[^/]+/)(advancement|loot_table|recipe|structure)/"""), "\$1\$2s/")
                        .replaceFirst(Regex("""^(data/[^/]+/tags/)(block|entity_type|fluid|item)/"""), "\$1\$2s/")
            }
            includeEmptyDirs = false
            doLast {
                // Below 1.20.5 a loot match_tool predicate uses the old enchantment form (the silk-touch branch of an
                // ore loot table).
                if (lootMatchTool) {
                    project.fileTree(pr.destinationDir).matching {
                        include("data/*/loot_tables/**/*.json")
                    }.forEach { file ->
                        val loot = groovy.json.JsonSlurper().parse(file)
                        legacyMatchTool(loot)
                        file.writeText(groovy.json.JsonOutput.toJson(loot), Charsets.UTF_8)
                    }
                }
                val metadata = File(pr.destinationDir, "pack.mcmeta")
                if (metadata.isFile) {
                    writeLegacyPackMeta(metadata, packFormats)
                }
            }
        }
    }

    // Static Eclipse project per node (unique name <modId>-<loader>-<mc>), with tools/ecj.prefs merged into its JDT
    // settings (the same severities as ecjCheck) and duplicate source folders removed.
    val nodeEclipseName = "${neroland.modId}-${parent!!.name}-$name"
    apply(plugin = "eclipse")
    configure<EclipseModel> {
        project {
            name = nodeEclipseName
            // Strip Loom's Buildship nature so VS Code imports the static .classpath instead of a live Gradle import.
            file {
                whenMerged(Action<org.gradle.plugins.ide.eclipse.model.Project> {
                    natures.removeAll { it.startsWith("org.eclipse.buildship") }
                    buildCommands.removeAll { it.name.startsWith("org.eclipse.buildship") }
                })
            }
        }
        jdt {
            file {
                withProperties {
                    val props = this
                    val prefsFile = rootProject.file("tools/ecj.prefs")
                    if (prefsFile.exists()) {
                        val loaded = Properties()
                        prefsFile.inputStream().use { loaded.load(it) }
                        loaded.stringPropertyNames().forEach { k ->
                            props.setProperty(k, loaded.getProperty(k))
                        }
                    }
                }
            }
        }
        // Loom/ModDevGradle + the eclipse plugin can emit the same generated source dir twice (once with
        // excluding="**"), which Eclipse rejects. Keep one entry per path, preferring the non-excluded one.
        classpath {
            file {
                whenMerged(Action<Classpath> {
                    val byPath = LinkedHashMap<String, org.gradle.plugins.ide.eclipse.model.ClasspathEntry>()
                    val excludesOf = { e: Any -> if (e is SourceFolder) e.excludes else emptySet<String>() }
                    val pathOf = { e: Any -> (e as org.gradle.plugins.ide.eclipse.model.AbstractClasspathEntry).path }
                    entries.forEach { e ->
                        if (e.kind == "src") {
                            val prev = byPath[pathOf(e)]
                            if (prev == null) {
                                byPath[pathOf(e)] = e
                            } else {
                                val prevAll = excludesOf(prev).contains("**")
                                val curAll = excludesOf(e).contains("**")
                                if (prevAll && !curAll) {
                                    byPath[pathOf(e)] = e
                                }
                            }
                        }
                    }
                    val keep = byPath.values.toSet()
                    entries.removeAll { it.kind == "src" && it !in keep }
                })
            }
        }
    }
}

// Python helper tasks. Python is auto-detected (python/py/python3 + pyenv shims); override with -PpythonCmd=<path>.
fun registerPythonTasks() {
    val repoRoot = rootProject.projectDir
    val pythonOverride = providers.gradleProperty("pythonCmd").orNull
    val pyenv = pyenvRoot()
    if (neroland.syncModels) {
        // Bidirectional Blockbench <-> Java entity-model sync (tools/model_sync.py --multiloader). Standalone, never
        // wired into compileJava. -PmodelSyncArgs=--check reports drift, --to-java forces .bbmodel -> Java.
        tasks.register("syncModels") {
            group = neroland.taskGroup
            description = "Sync entity-model Blockbench <-> Java for common (tools/model_sync.py --multiloader)."
            val extraArgs = argList(providers.gradleProperty("modelSyncArgs").getOrElse(""))
            doLast {
                val candidates = pythonCandidates(pythonOverride, pyenv)
                val python = findPython(candidates, repoRoot)
                        ?: throw GradleException(
                                "model_sync: no Python found (tried $candidates); set -PpythonCmd=<path>. " +
                                "Detected pyenv root: $pyenv")
                runPythonTool(python, listOf("tools/model_sync.py", "--multiloader") + extraArgs, repoRoot, "model_sync")
            }
        }
    }
    val scripts = neroland.genAssetsScripts
    if (scripts.isNotEmpty()) {
        // Regenerate procedural assets into common (ADDITIVE: existing assets are skipped unless the script is
        // told otherwise through -PgenAssetsArgs, e.g. --force).
        tasks.register("genAssets") {
            group = neroland.taskGroup
            description = "Regenerate generated assets into common (${scripts.joinToString { it.substringAfterLast('/') }}; additive)."
            val extraArgs = argList(providers.gradleProperty("genAssetsArgs").getOrElse(""))
            doLast {
                val python = findPython(pythonCandidates(pythonOverride, pyenv), repoRoot)
                        ?: throw GradleException("genAssets: no Python found; set -PpythonCmd=<path>. pyenv root: $pyenv")
                scripts.forEach { script ->
                    runPythonTool(python, listOf(script, "--multiloader") + extraArgs, repoRoot, script)
                }
            }
        }
    }
}

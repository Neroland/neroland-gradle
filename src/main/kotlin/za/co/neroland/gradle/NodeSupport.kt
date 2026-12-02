package za.co.neroland.gradle

import org.gradle.api.Project
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.testing.Test
import org.gradle.language.jvm.tasks.ProcessResources
import java.io.File
import java.nio.file.FileSystems

// Shared pieces of the three loader conventions. Each loader script calls these, then adds its own wiring.

/** The root `neroland { }` settings. */
val Project.neroland: NerolandExtension
    get() = rootProject.extensions.getByType(NerolandExtension::class.java)

/** This node's `nerolandNode` facts. */
val Project.nerolandNode: NerolandNodeExtension
    get() = extensions.getByType(NerolandNodeExtension::class.java)

fun Project.rootProp(name: String): String = rootProject.property(name).toString()

val Project.mainSourceSet get() = extensions.getByType(SourceSetContainer::class.java).getByName("main")
val Project.testSourceSet get() = extensions.getByType(SourceSetContainer::class.java).getByName("test")

/** Creates `nerolandNode`, names the jar, and pulls in the shared common source + resources. */
fun Project.nerolandNodeSetup(loader: String): NerolandNodeExtension {
    val node = extensions.create("nerolandNode", NerolandNodeExtension::class.java, this, loader)
    // Distinct, descriptive jar name per cell (the node project is named after the MC version, so the default
    // jar would be "<mc>-<version>.jar" and collide with the other loaders' cell of the same version).
    extensions.getByType(org.gradle.api.plugins.BasePluginExtension::class.java)
            .archivesName.set("${neroland.modId}-$loader-${node.mc}")
    mainSourceSet.java.srcDir(rootProject.extensions.extraProperties["commonJava"]!!)
    mainSourceSet.resources.srcDir(rootProject.extensions.extraProperties["commonResources"]!!)
    if (!neroland.accessTransformer(node.mc)) {
        tasks.named("processResources", ProcessResources::class.java) {
            exclude("META-INF/accesstransformer.cfg")
        }
    }
    return node
}

/**
 * Publishes this cell's jar as `<group>:<modId>-<loader>-<mc>:<version>` to Maven Local and to this mod's GitHub
 * Packages repository. Dependency-free POM on purpose: consumers resolve Minecraft + the loader themselves.
 * Credentials: gpr.user/gpr.key, else GITHUB_ACTOR/GITHUB_TOKEN, read lazily so a build without them works.
 * Publishes only build artifacts + version strings, no personal data.
 */
fun Project.nerolandPublishing(artifactTask: String) {
    pluginManager.apply("maven-publish")
    val node = nerolandNode
    extensions.configure(PublishingExtension::class.java) {
        publications.register("mod", MavenPublication::class.java) {
            groupId = rootProp("mod_group_id")
            artifactId = "${neroland.modId}-${node.loader}-${node.mc}"
            version = rootProp("mod_version")
            artifact(tasks.named(artifactTask))
        }
        repositories.maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/Neroland/${neroland.githubRepo}")
            credentials {
                username = providers.gradleProperty("gpr.user").orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
                password = providers.gradleProperty("gpr.key").orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
            }
        }
    }
}

/** Adds JUnit 5 + the shared common/src/test/java tests (when this loader is in `testLoaders`). */
fun Project.nerolandTests(inheritMainClasspath: Boolean): Boolean {
    if (nerolandNode.loader !in neroland.testLoaders) {
        return false
    }
    testSourceSet.java.srcDir("${rootProject.projectDir}/common/src/test/java")
    if (inheritMainClasspath) {
        // Loom/ForgeGradle have no `addModdingDependenciesTo`; the tests inherit main's resolved classpath.
        configurations.getByName("testCompileClasspath").extendsFrom(configurations.getByName("compileClasspath"))
        configurations.getByName("testRuntimeClasspath").extendsFrom(configurations.getByName("runtimeClasspath"))
    }
    dependencies.add("testImplementation", dependencies.platform("org.junit:junit-bom:6.1.3"))
    dependencies.add("testImplementation", "org.junit.jupiter:junit-jupiter")
    dependencies.add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")
    tasks.named("test", Test::class.java) { useJUnitPlatform() }
    return true
}

/** The Neroland Core dependency notation for this node, or null when the mod does not depend on Core. */
fun Project.nerolandCoreNotation(): String? {
    if (!neroland.dependsOnCore) {
        return null
    }
    val node = nerolandNode
    val v = node.prop("nerolandcore_version") ?: throw org.gradle.api.GradleException("Missing nerolandcore_version")
    return "za.co.neroland.nerolandcore:nerolandcore-${node.loader}-${node.mc}:$v"
}

/**
 * Registers `generateModMetadata`: expands `<loader>/src/main/templates` into a generated resources dir (never a
 * raw template in src/main/resources, so the IDE copies only the expanded manifest). [defaults] are the
 * loader's tokens; `neroland.metadataTokens` and `nerolandNode.tokens` are merged over them after the node script
 * ran. Unused tokens are harmless.
 */
fun Project.nerolandModMetadata(defaults: Map<String, Any?>, configure: ProcessResources.() -> Unit = {}): TaskProvider<ProcessResources> {
    val branchDir = parent!!.projectDir
    val task = tasks.register("generateModMetadata", ProcessResources::class.java) {
        from("$branchDir/src/main/templates")
        into(layout.buildDirectory.dir("generated/sources/modMetadata"))
    }
    mainSourceSet.resources.srcDir(task)
    afterEvaluate {
        val props = LinkedHashMap<String, Any?>()
        props["mod_id"] = rootProp("mod_id")
        props["mod_version"] = rootProp("mod_version")
        props["mod_name"] = rootProp("mod_name")
        props["mod_authors"] = rootProp("mod_authors")
        props["mod_license"] = rootProp("mod_license")
        neroland.useCoreTokens(this, props)
        props.putAll(defaults)
        props.putAll(neroland.metadataTokens)
        props.putAll(nerolandNode.tokens)
        task.configure {
            inputs.properties(props)
            expand(props)
            configure()
        }
    }
    return task
}

private fun NerolandExtension.useCoreTokens(project: Project, props: MutableMap<String, Any?>) {
    if (dependsOnCore) {
        val v = project.nerolandNode.prop("nerolandcore_version")
        // Floor the required Core version at what this jar compiles against, so the loader refuses a Core too old
        // to have the APIs it references instead of crashing at registration.
        props["nerolandcore_version"] = v
        props["nerolandcore_version_range"] = "[$v,2.0)"
    }
}

/**
 * Bundles the wiki/ Markdown pages under assets/<modId>/wiki/ (plus a generated index.json) so the link module's wiki section
 * can serve them; wiki/ stays the single source of truth.
 */
fun Project.nerolandWikiResources(): TaskProvider<Copy>? {
    if (!neroland.wikiResources) {
        return null
    }
    val modId = neroland.modId
    val excludes = neroland.wikiExcludes
    val task = tasks.register("generateWikiResources", Copy::class.java) {
        val wikiSrcDir = rootProject.file("wiki")
        from(wikiSrcDir) {
            include("*.md")
            exclude(excludes)
            into("assets/$modId/wiki")
        }
        into(layout.buildDirectory.dir("generated/sources/wiki"))
        val outDir = layout.buildDirectory.dir("generated/sources/wiki/assets/$modId/wiki")
        doLast {
            val matcher = excludes.map { FileSystems.getDefault().getPathMatcher("glob:$it") }
            writeWikiIndex(wikiSrcDir, outDir.get().asFile) { f -> matcher.none { m -> m.matches(f.toPath().fileName) } }
        }
    }
    mainSourceSet.resources.srcDir(task)
    return task
}

/**
 * ecjCheck: runs the Eclipse compiler (the analyzer VS Code's Java extension uses) over this node's main sources
 * with the repo-root tools/ecj.prefs. Warnings are reported; the task fails only on errors. Arguments go through an
 * @argfile so long source lists stay under the Windows command-line limit.
 */
fun Project.nerolandEcjCheck() {
    val ecj = configurations.create("ecj")
    dependencies.add("ecj", "org.eclipse.jdt:ecj:${neroland.ecjVersion}")
    val loader = nerolandNode.loader
    tasks.register("ecjCheck", JavaExec::class.java) {
        group = "verification"
        description = "Run the Eclipse (IDE) analyzer over common + $loader main sources and report its diagnostics."
        notCompatibleWithConfigurationCache("assembles the analysis classpath at execution time")
        dependsOn(tasks.named("compileJava"))
        classpath = ecj
        mainClass.set("org.eclipse.jdt.internal.compiler.batch.Main")
        val exec = this
        doFirst {
            val main = mainSourceSet
            val analysisCp = (main.compileClasspath.files + main.output.files)
                    .filter { it.exists() }
                    .joinToString(File.pathSeparator)
            // The source files (honouring the source set's excludes), one per line with forward slashes.
            val sources = File(exec.temporaryDir, "sources.txt")
            sources.writeText(main.java.files.joinToString("\n") { it.absolutePath.replace('\\', '/') } + "\n")
            // No '-warn:' override: tools/ecj.prefs is the single source of truth for severities. A CLI -warn:+token
            // forces a category on regardless of the prefs `ignore`.
            exec.args = listOf(
                    "--release", "${project.extensions.extraProperties["javaRelease"]}",
                    "-proc:none",
                    "-d", "none",
                    "-properties", rootProject.file("tools/ecj.prefs").absolutePath,
                    "-annotationpath", "CLASSPATH",
                    "-classpath", analysisCp,
                    "@" + sources.absolutePath.replace('\\', '/'),
            )
        }
    }
}

/** Optional recipe-viewer coordinates for this node (null when the mod or this line has none). */
class RecipeViewers(project: Project, emiLoader: String) {
    private val node = project.nerolandNode
    private val on = project.neroland.recipeViewers
    val jeiVersion: String? = if (on) node.prop("jei_version_${node.mc}") else null
    val emiFile: String? = if (on) node.prop("emi_file_${emiLoader}_${node.mc}") else null
    /** Official EMI (dev.emi on TerraformersMC) for lines the unofficial 26.x port does not cover. */
    val emiVersion: String? = if (on) node.prop("emi_version_${node.mc}") else null
    val emiPort = "curse.maven:emi-unofficial-port-unstable-1544558"
}

package za.co.neroland.gradle

import org.gradle.api.Project

/**
 * A mechanical rename for Minecraft lines older than the source state (the source is written for 26.x).
 * Applied, in order, to the shared common/ Java source (and to Stonecutter's generated loader source) of every
 * node whose version is below [below], after Stonecutter's own `//?` processing. [from] is a Java regex and
 * [to] a Java replacement string (`$1` = group 1), exactly as String.replaceAll reads them.
 */
data class LegacyRename(val below: String, val from: String, val to: String)

/** A sibling Nero mod resolved from GitHub Packages (`https://maven.pkg.github.com/Neroland/<repo>`). */
data class Sibling(val id: String, val repo: String, val group: String)

/** Extra rewrite applied to every recipe JSON on Minecraft lines older than 1.21.2. */
fun interface RecipeTransform {
    /** [toLegacyIngredient] turns a short-form ingredient ("id" / "#tag" / list) into the object form. */
    fun apply(json: MutableMap<String, Any?>, toLegacyIngredient: (Any?) -> Any?)
}

class LegacyRecipesSpec {
    /** Rewrite short-form recipe ingredients to the pre-1.21.2 object form. */
    var enabled: Boolean = true
    /** Below 1.20.5, also rewrite `inventory_changed` predicates in `advancement/recipes/` unlocks. */
    var unlocks: Boolean = true
    /** Top-level recipe keys whose value is an ingredient (besides `key` and `ingredients`). */
    val ingredientKeys: MutableList<String> = mutableListOf("ingredient", "template", "base", "addition")
    internal val transforms = mutableListOf<RecipeTransform>()

    /** Adds a per-recipe rewrite that runs after the built-in conversion, before the file is written. */
    fun transform(transform: RecipeTransform) {
        transforms += transform
    }
}

/**
 * The per-mod settings, configured once in the mod's `stonecutter.gradle.kts` (`neroland { ... }`) and read
 * by the controller and the three loader conventions. Every default is Neroland Core's behaviour.
 */
open class NerolandExtension(project: Project) {
    /** The mod id (`mod_id` in gradle.properties). Names jars, artifacts, mixin configs and the logo. */
    var modId: String = project.property("mod_id").toString()

    /** The GitHub repository under Neroland/ this mod publishes to. */
    var githubRepo: String = modId

    /** Group of the helper tasks (syncModels, genAssets). */
    var taskGroup: String = modId

    // ---- dependencies and repositories --------------------------------------------------------------

    /** Depend on Neroland Core (`nerolandcore_version`): repository, per-loader dependency, metadata tokens. */
    var dependsOnCore: Boolean = false

    private val siblingList = mutableListOf<Sibling>()

    /** Sibling mods resolved from GitHub Packages. */
    val siblings: List<Sibling> get() = siblingList

    /** Resolves a sibling Nero mod from GitHub Packages (repository only; declare the dependency yourself). */
    fun sibling(id: String, repo: String = id, group: String = "za.co.neroland.$id") {
        siblingList += Sibling(id, repo, group)
    }

    /** Shorthand for several [sibling] calls with default repository names. */
    fun siblings(vararg ids: String) = ids.forEach { sibling(it) }

    /** Put mavenLocal() first in every node. Defaults to on when the mod consumes Core or a sibling. */
    var mavenLocalFirst: Boolean? = null

    /** JEI (BlameJared) + EMI (CurseMaven) repositories and the optional recipe-viewer dependencies. */
    var recipeViewers: Boolean = true

    /** TerraformersMC maven for official EMI (`emi_version_<mc>`). Defaults to on when such a key exists. */
    var terraformersMaven: Boolean =
            project.providers.gradlePropertiesPrefixedBy("emi_version_").get().isNotEmpty()

    // ---- source processing -------------------------------------------------------------------------

    /** Start the rename list with Core's baseline ([CORE_RENAMES]). */
    var coreRenames: Boolean = true
    internal val extraRenames = mutableListOf<LegacyRename>()

    /** Appends a mod-specific rename after Core's baseline. */
    fun rename(below: String, from: String, to: String) {
        extraRenames += LegacyRename(below, from, to)
    }

    val legacyRenames: List<LegacyRename>
        get() {
            val base: List<LegacyRename> = if (coreRenames) CORE_RENAMES else emptyList()
            return base + extraRenames
        }

    // ---- legacy resources --------------------------------------------------------------------------

    val legacyRecipes = LegacyRecipesSpec()
    fun legacyRecipes(action: LegacyRecipesSpec.() -> Unit) = legacyRecipes.action()

    /** Below 1.21.4: derive `models/item/<id>.json` from the 1.21.4+ `items/` definitions. */
    var legacyItemModels: Boolean = true

    /** 1.20-1.20.4: rewrite loot `match_tool` predicates to the pre-1.20.5 form. */
    var legacyLootMatchTool: Boolean = true

    /** Below 1.21.5: rewrite advancement backgrounds from asset ids to full texture paths. */
    var legacyAdvancementBackgrounds: Boolean = false

    // ---- loaders -----------------------------------------------------------------------------------

    /** Sentry SDK version: the compile dependency and the bundled jar on every loader. */
    var sentryVersion: String = "8.68.0"

    private var mixinConfigsOverride: List<String>? = null

    /** Mixin configs named in the jar manifest / mods.toml / refmap wiring. Default `<modId>-common.mixins.json`. */
    var mixinConfigs: List<String>
        get() = mixinConfigsOverride ?: listOf("$modId-common.mixins.json")
        set(value) {
            mixinConfigsOverride = value
        }

    private var logoFileOverride: String? = null

    /** The square logo `mod_logo_entry` points at. Default `<modId>_logo.png`. */
    var logoFile: String
        get() = logoFileOverride ?: "${modId}_logo.png"
        set(value) {
            logoFileOverride = value
        }

    /** Loaders whose nodes run the shared common/src/test JUnit tests. */
    var testLoaders: Set<String> = setOf("neoforge")

    /** Bundle the wiki/ Markdown pages (+ index.json) under assets/<modId>/wiki/ in every jar. */
    var wikiResources: Boolean = false

    /** Ant patterns (relative to wiki/) left out of the bundled wiki. */
    var wikiExcludes: List<String> = emptyList()

    /** NeoForge mods.toml: below this version, dependencies use `mandatory` and mixins go in the manifest. */
    var legacyDependencyBelow: String = "1.20.4"

    /** Whether a node of this Minecraft version uses common/'s META-INF/accesstransformer.cfg. */
    var accessTransformer: (String) -> Boolean = { true }

    /** Forge: keep the JarJar metadata out of the plain (Maven) jar and add it to the jarJar jar only. */
    var forgeJarJarMetadataSplit: Boolean = true

    /** Fabric, obfuscated lines: the access widener under `fabric/src/main/accesswidener/` for a version. */
    var fabricLegacyAccessWidener: (String) -> String = { "$it.accesswidener" }

    /** Extra template tokens for every loader's mod metadata (loader-specific ones go on `nerolandNode`). */
    val metadataTokens: MutableMap<String, Any?> = linkedMapOf()

    /** The Eclipse compiler `ecjCheck` runs. Pinned so analysis is reproducible. */
    var ecjVersion: String = "3.47.0"

    // ---- python helpers ----------------------------------------------------------------------------

    /** Register `syncModels` (tools/model_sync.py --multiloader). */
    var syncModels: Boolean = true

    /** Scripts `genAssets` runs, each with `--multiloader` + `-PgenAssetsArgs`. Empty = no genAssets task. */
    var genAssetsScripts: List<String> = listOf("tools/gen_textures.py", "tools/gen_bbmodels.py")

    fun useMavenLocalFirst(): Boolean = mavenLocalFirst ?: (dependsOnCore || siblings.isNotEmpty())

    companion object {
        /** Neroland Core's rename baseline. Every mod gets it; repos append their own with [rename]. */
        val CORE_RENAMES: List<LegacyRename> = listOf(
            // 1.21.11 renamed ResourceLocation -> Identifier and ResourceKey.location() -> identifier().
            LegacyRename("1.21.11", """\bIdentifier\b""", "ResourceLocation"),
            LegacyRename("1.21.11", """\.identifier\(\)""", ".location()"),
            LegacyRename("1.21", """\b((?:net\.minecraft\.resources\.)?ResourceLocation)\s*\.(?:fromNamespaceAndPath|parse|withDefaultNamespace)\(""", "new \$1("),
            LegacyRename("1.20.5", """\bSpawnPlacementType\b""", "SpawnPlacements.Type"),
            LegacyRename("1.20.5", """import net\.minecraft\.world\.entity\.SpawnPlacements\.Type;""", ""),
            LegacyRename("1.20.5", """import net\.minecraft\.network\.RegistryFriendlyByteBuf;""", "import net.minecraft.network.FriendlyByteBuf;"),
            LegacyRename("1.20.5", """\bRegistryFriendlyByteBuf\b""", "FriendlyByteBuf"),
            LegacyRename("1.20.5", """import net\.minecraft\.network\.codec\.StreamCodec;""", "import za.co.neroland.nerolandcore.network.legacy.LegacyStreamCodec;"),
            LegacyRename("1.20.5", """\bStreamCodec\b""", "LegacyStreamCodec"),
            LegacyRename("1.20.5", """import net\.minecraft\.network\.protocol\.common\.custom\.CustomPacketPayload;""", "import za.co.neroland.nerolandcore.network.legacy.LegacyPayload;"),
            LegacyRename("1.20.5", """(?<![.\w])CustomPacketPayload\b""", "LegacyPayload"),
            LegacyRename("1.21", """\bRegisterSpawnPlacementsEvent\b""", "SpawnPlacementRegisterEvent"),
            // 26.1 renamed GuiGraphics -> GuiGraphicsExtractor and its drawString(..) -> text(..). The text()
            // rename is keyed on the receiver names used for the graphics object (g / graphics).
            LegacyRename("26.1", """\bGuiGraphicsExtractor\b""", "GuiGraphics"),
            // 1.21.1-1.21.4 have no SavedDataType and an abstract NBT SavedData.save(..). Core ships look-alikes
            // in data.compat; stores are declared through data.SavedDataCompat, so only these two lines differ.
            LegacyRename("1.21.5", """import net\.minecraft\.world\.level\.saveddata\.SavedDataType;""",
                    "import za.co.neroland.nerolandcore.data.compat.SavedDataType;"),
            LegacyRename("1.21.5", """(\bclass\s+\w+\s+)extends\s+SavedData\b""",
                    "\$1extends za.co.neroland.nerolandcore.data.compat.CodecSavedData"),
            LegacyRename("26.1", """\b(g|graphics|guiGraphics)\.text\(""", "\$1.drawString("),
            // 1.21.2 renamed Registry.get(ResourceLocation|ResourceKey) -> getValue(..) (same arguments, same result).
            // Keyed on BuiltInRegistries receivers so Map.Entry/BlockState getValue(..) calls are left alone.
            LegacyRename("1.21.2", """\b(BuiltInRegistries\.[A-Z_]+)\.getValue\(""", "\$1.get("),
            // 1.21.1-1.21.5 have no ValueInput/ValueOutput. Core ships look-alikes in data.compat; the save/load
            // overrides themselves are //? blocks.
            LegacyRename("1.21.6", """import net\.minecraft\.world\.level\.storage\.ValueInput;""",
                    "import za.co.neroland.nerolandcore.data.compat.ValueInput;"),
            LegacyRename("1.21.6", """import net\.minecraft\.world\.level\.storage\.ValueOutput;""",
                    "import za.co.neroland.nerolandcore.data.compat.ValueOutput;"),
            // Loader APIs renamed for 26.1: Fabric Transfer's ContainerStorage was InventoryStorage, the payload
            // registries were playS2C/playC2S; Forge's ModList was an instance (ModList.get()).
            LegacyRename("26.1", """\bContainerStorage\b""", "InventoryStorage"),
            LegacyRename("26.1", """PayloadTypeRegistry\.clientboundPlay\(\)""", "PayloadTypeRegistry.playS2C()"),
            LegacyRename("26.1", """PayloadTypeRegistry\.serverboundPlay\(\)""", "PayloadTypeRegistry.playC2S()"),
            LegacyRename("26.1", """\bModList\.(getMods|isLoaded|getModContainerById)\(""", "ModList.get().\$1("),
        )
    }
}

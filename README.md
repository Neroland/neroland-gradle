# neroland-gradle

Shared Gradle convention plugins for the Neroland Minecraft mods. Every mod uses the same flattened cross-loader
layout (`common/`, `fabric/`, `forge/`, `neoforge/`, a Stonecutter version tree of `:<loader>:<mc>` nodes); these
plugins hold that build once, so a mod's scripts keep only what the mod does differently.

Requires Gradle 9.x and JDK 25 to run the build (nodes compile for Java 17, 21 or 25 through toolchains).

## Plugins

| Id | Applied in | What it does |
|----|------------|--------------|
| `za.co.neroland.settings` | `settings.gradle.kts` | foojay, Stonecutter, the version tree from `mc_versions` (Fabric on every line; NeoForge and Forge on every line that pins `neo_version_<mc>` / `forge_version_<mc>`), Kotlin controller + `build.gradle.kts` central script. Puts every plugin below on the build classpath at pinned versions. |
| `za.co.neroland.controller` | `stonecutter.gradle.kts` | group/version, Java release per line (17 / 21 / 25), repositories, Stonecutter processing of `common/` (main + test) with legacy renames, `resources-<mc>` overlays, legacy datapack rewrites, 1.20.x resource rewrites, static Eclipse projects, `syncModels` / `genAssets`. |
| `za.co.neroland.neoforge` | `neoforge/build.gradle.kts` | ModDevGradle node: jar name, common source, Maven publication, Sentry JarJar, JEI/EMI, unit tests, `neoforge.mods.toml` tokens (and `mods.toml` below 1.20.5), legacy NeoForge POM variants, runs, `ecjCheck`. |
| `za.co.neroland.forge` | `forge/build.gradle.kts` | ForgeGradle 7 node: JarJar (with the metadata split), Renamer + mixin refmaps below 1.20.5, Sentry, JEI/EMI, `mods.toml` tokens, runs, `ecjCheck`. |
| `za.co.neroland.fabric` | `fabric/build.gradle.kts` | Loom node (`fabric-loom` on 26.x, `fabric-loom-remap` on obfuscated lines): Sentry `include`, JEI/EMI, `fabric.mod.json` tokens, per-line access widener, runs, `ecjCheck`. |

Pinned plugin versions: Stonecutter 0.10.1, ModDevGradle 2.0.150, Fabric Loom 1.20.2, ForgeGradle 7.0.42,
JarJar 0.2.3, Renamer 1.2.0, foojay 1.0.0.

## Using it

`settings.gradle.kts`:

```kotlin
pluginManagement {
    repositories {
        mavenLocal()   // a local build of this repo (./gradlew publishToMavenLocal) wins
        // GitHub Packages needs a token even for public packages; without one the repository is left out.
        val gprUser = providers.gradleProperty("gpr.user").orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
        val gprKey = providers.gradleProperty("gpr.key").orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
        if (gprUser != null && gprKey != null) {
            maven {
                name = "NerolandGradle"
                url = uri("https://maven.pkg.github.com/Neroland/neroland-gradle")
                credentials {
                    username = gprUser
                    password = gprKey
                }
                content { includeGroupByRegex("""za\.co\.neroland(\..+)?""") }
            }
        }
        maven("https://maven.fabricmc.net/")
        maven("https://maven.neoforged.net/releases/")
        maven("https://maven.minecraftforge.net/")
        maven("https://maven.kikugie.dev/releases")
        // Optional: Google's Maven Central mirror for the plugins' own dependencies (see "Maven Central mirror").
        if (providers.gradleProperty("neroland.centralMirror").orNull != "false") {
            maven {
                name = "MavenCentralMirror"
                url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
                mavenContent {
                    releasesOnly()
                    excludeGroupByRegex("""za\.co\.neroland(\..+)?""")
                    excludeGroupByRegex("""net\.(fabricmc|neoforged|minecraftforge)(\..+)?""")
                    excludeGroupByRegex("""dev\.kikugie(\..+)?""")
                }
            }
        }
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("za.co.neroland.settings") version "0.6.2"
}

rootProject.name = "mymod"

```

The main target (Stonecutter's reset point, the state the sources are committed in) is always the newest line in
`mc_versions`; every older line is a backport. A repo whose sources are still in an older line's state sets the
Gradle property `neroland.vcsVersion` (in `gradle.properties`, e.g. `neroland.vcsVersion=26.2`) and gets a warning on
every build until it is switched; `-Pneroland.requireNewestMain=true` makes that a failure. A `vcsVersion` in the
`neroland { }` block of `settings.gradle.kts` is read too late to matter; use the property.

To switch a repo when a new line is added: run `./gradlew stonecutterSwitchTo<newest>` (the "Set active project to
<newest>" task) so Stonecutter rewrites the `//?` comments and `stonecutter active`, remove `neroland.vcsVersion`
(and the dead `vcsVersion` line in `settings.gradle.kts`), set `minecraft_version=<newest>`, then build every cell.
Keep the switch in its own commit.

Set `gpr.user` / `gpr.key` (a token with `read:packages`) in `~/.gradle/gradle.properties`, or `GITHUB_ACTOR` /
`GITHUB_TOKEN` in CI. Without credentials only Maven Local is consulted, and an unguarded repository with null
credentials fails the build ("Username must not be null").

`stonecutter.gradle.kts`:

```kotlin
plugins {
    id("za.co.neroland.controller")
}

stonecutter active "26.2"   // keep this literal: Stonecutter rewrites it on a version switch

neroland {
    dependsOnCore = true
}
```

Each `<loader>/build.gradle.kts` applies its plugin and adds only the mod's own wiring, which runs after the
convention:

```kotlin
plugins {
    id("za.co.neroland.neoforge")
}
```

`gradle.properties` keeps every key the scripts used before: `mod_id`, `mod_name`, `mod_version`, `mod_group_id`,
`mod_authors`, `mod_license`, `mc_versions`, `fabric_loader_version`, and the per-line pins
(`neo_version_<mc>`, `forge_version_<mc>`, `fabric_api_version_<mc>`, optional `jei_version_<mc>`,
`jei_fabric_<mc>` (`false` = common API only on Fabric), `emi_file_<loader>_<mc>`, `emi_version_<mc>`, `mc_floor_<mc>`,
`mc_ceiling_<mc>`, `nerolandcore_version`). Optional `neroland.centralMirror=false` turns the Maven Central mirror off.

## Maven Central mirror

Maven Central answers the parallel builds of a full cell matrix with HTTP 429. Every Maven Central lookup the
plugins declare therefore goes to Google's mirror first,
`https://maven-central.storage-download.googleapis.com/maven2/`, with `mavenCentral()` kept right after it as the
fallback (Gradle moves on after a 404). The mirror is releases-only and is never asked for groups that are not on
Central (Mojang, Fabric, NeoForge, Forge, MCP, JEI, CurseMaven, EMI, Stonecutter, Neroland); the list is
`CentralMirror.NON_CENTRAL_GROUPS`. Central itself is not asked for them either (except Stonecutter's
`dev.kikugie`), and that includes the Central entry Loom adds on its own. The loader mavens and BlameJared are never
asked for Neroland artifacts (`za.co.neroland.*`, `CentralMirror.NERO_GROUP`): those come only from mavenLocal and
GitHub Packages. No remote repository is asked for what Loom keeps on disk (`remapped.*` and `loom:mappings`,
`CentralMirror.LOCAL_GROUPS`).

- Project repositories (every loader node, from the controller) and the Forge node's own repositories use it.
- The settings plugin puts it first in `pluginManagement` for plugins resolved after it. The settings plugin itself,
  and the plugins it pins (Loom, ModDevGradle, ForgeGradle, Stonecutter, foojay) with their dependencies, are resolved
  before it runs, through the mod's own `pluginManagement` block. A mod that wants the mirror there too adds it to
  that block, as in the example above, ahead of `gradlePluginPortal()` and `mavenCentral()`.
- Turn it off with `-Pneroland.centralMirror=false` or `neroland.centralMirror=false` in `gradle.properties` (also
  `~/.gradle/gradle.properties`). The flag is read by the plugins and by the snippet above.

The mirror is fetched over HTTPS like Central and carries no credentials; it only sees artifact coordinates.

## JEI on Fabric

JEI publishes different artifacts per Minecraft line and version, so a Fabric node picks its JEI dependencies from
`jei_version_<mc>` and a table in `JeiFabric` (checked against `maven.blamejared.com`):

| Lines | Compile | Dev runtime |
|-------|---------|-------------|
| 26.x (de-obfuscated) | `common-api`, `fabric-api` | `fabric` |
| 1.20.1 (JEI 15.18.0.78+), 1.21.1 (19.16.5.187+), 1.21.5 (21.3.0.17+), 1.21.7-1.21.11 | `common-api-intermediary`, `fabric-api` (remapped) | `fabric` (remapped) |
| 1.20, 1.20.2, 1.20.4, 1.20.6, 1.21, and the older JEI builds above | `common-api` (Mojang names), `fabric-api` (remapped, non-transitive) | `fabric` (remapped, non-transitive) |
| 1.21.4, 1.21.5 before 21.3.0.17 | `common-api` only (no Fabric JEI build) | none |
| 1.20.3, 1.20.5, 1.21.2, 1.21.3, 1.21.6 | none: JEI publishes nothing; the node logs that it skips JEI | none |

`jei_fabric_<mc>=false` still forces the common API only on an obfuscated line. It is no longer needed to work
around a missing artifact.

## `neroland { }` reference (stonecutter.gradle.kts)

Every default is Neroland Core's behaviour.

| Property | Default | Meaning |
|----------|---------|---------|
| `modId` | `mod_id` | Names jars, artifacts, mixin configs, the logo, the debug property (`-P<modId>Debug`). |
| `githubRepo` | `modId` | Repository under `Neroland/` the cells publish to. |
| `taskGroup` | `modId` | Group of `syncModels` / `genAssets`. |
| `dependsOnCore` | `false` | Adds Neroland Core (`nerolandcore_version`): GitHub Packages repository, the per-loader dependency (`implementation`, `modImplementation` on obfuscated Fabric) and the `nerolandcore_version` / `nerolandcore_version_range` (`[v,2.0)`) tokens. |
| `sibling(id, repo = id, group)` / `siblings(...)` | none | Repository for a sibling Nero mod on GitHub Packages. Declare the dependency yourself, e.g. `nerolandNode.siblingCompileOnly("neroeconomy", v)`. |
| `mavenLocalFirst` | on with Core or siblings | `mavenLocal()` first in every node. |
| `recipeViewers` | `true` | BlameJared + CurseMaven repositories and the JEI/EMI dependencies when their keys exist (Fabric: see [JEI on Fabric](#jei-on-fabric)). |
| `terraformersMaven` | on if any `emi_version_*` key | TerraformersMC repository for official EMI. |
| `coreRenames` | `true` | Start the legacy rename list with Core's baseline (`NerolandExtension.CORE_RENAMES`). |
| `rename(below, from, to)` | none | Appends a regex rename applied to `common/` for nodes below `below`. |
| `legacyRecipes { enabled; unlocks; ingredientKeys; transform { } }` | on, unlocks on | Pre-1.21.2 recipe rewrite (object ingredients, 1.20.x results, recipe-unlock advancements below 1.20.5). |
| `legacyItemModels` | `true` | Below 1.21.4: derive `models/item` from the `items/` definitions. |
| `legacyLootMatchTool` | `true` | 1.20-1.20.4: rewrite loot `match_tool` predicates. |
| `legacyAdvancementBackgrounds` | `false` | Below 1.21.5: rewrite advancement backgrounds to texture paths. |
| `sentryVersion` | `8.68.0` | Sentry SDK compiled against and bundled on every loader. |
| `mixinConfigs` | `<modId>-common.mixins.json` | Configs for the legacy manifest entry, mods.toml and Forge refmaps. |
| `logoFile` | `<modId>_logo.png` | `mod_logo_entry` target. |
| `testLoaders` | `neoforge` | Loaders that run `common/src/test/java`. |
| `wikiResources`, `wikiExcludes` | off | Bundle `wiki/` pages + `index.json` under `assets/<modId>/wiki/`. |
| `legacyDependencyBelow` | `1.20.4` | NeoForge: below this, `mandatory = true/false` replaces `type = "required"/"optional"`. |
| `accessTransformer` | `{ true }` | Per-version: use `common/.../META-INF/accesstransformer.cfg`. |
| `forgeJarJarMetadataSplit` | `true` | Forge: JarJar metadata only in the `-all` jar. |
| `fabricLegacyAccessWidener` | `{ "$it.accesswidener" }` | Obfuscated Fabric lines: file under `fabric/src/main/accesswidener/`. |
| `metadataTokens` | empty | Extra template tokens for every loader. |
| `ecjVersion` | `3.47.0` | Eclipse compiler used by `ecjCheck`. |
| `syncModels` | `true` | Register `syncModels` (`tools/model_sync.py --multiloader`, args `-PmodelSyncArgs`). |
| `genAssetsScripts` | `gen_textures.py`, `gen_bbmodels.py` | Scripts `genAssets` runs (`--multiloader` + `-PgenAssetsArgs`); empty = no task. |

## `nerolandNode` (every loader node)

`loader`, `mc`, `obfuscated`, `javaRelease`, `mcFloor`, `mcCeiling` (`mc_ceiling_<mc>` or the next minor line),
`tokens` (extra metadata tokens for this node), `eval(predicate)`, `prop(name)`, `siblingMc(id)`,
`siblingNotation(id, version)`, `siblingCompileOnly(id, version)`.

## Metadata tokens

Templates in `<loader>/src/main/templates` are expanded into `generateModMetadata`. Unused tokens are harmless.

- All loaders: `mod_id`, `mod_version`, `mod_name`, `mod_authors`, `mod_license`, plus the Core tokens when
  `dependsOnCore`.
- NeoForge: `mod_logo_entry`, `mod_mixin_entry`, `required_dependency`, `optional_dependency`,
  `minecraft_version_range`.
- Forge: `forge_loader_version_range` (`[major,)`), `forge_version_range` (`[build,)`), `minecraft_version_range`.
- Fabric: `fabric_loader_version`, `minecraft_version`, `minecraft_version_ceiling`, `minecraft_requirement`,
  `java_version`.

## Developing

```text
./gradlew build publishToMavenLocal
```

Bump `version` in `gradle.properties` and merge to `main` to publish: the Publish workflow builds, publishes to
GitHub Packages and tags `v<version>` when that tag does not exist yet. See [CHANGELOG.md](CHANGELOG.md).

# Changelog

All notable changes to the Neroland convention plugins. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org/).

## [0.6.3] - 2026-12-26

### Fixed

- Forge development runs (`runClient`, `runServer`) apply the mod's own mixins on Minecraft 1.21 and newer. Forge reads
  mixin configs only from a jar's manifest, and a development run has no jar, so the mixins were silently left out.
  Built jars are unchanged.

## [0.6.2] - 2026-12-26

### Fixed

- Fabric builds no longer ask Maven Central for artifacts it does not have. Loom adds its own Central repository
  without a content filter, so each Fabric cell asked Central for `net.fabricmc:*`, for sibling mods remapped by Loom
  (`remapped.*`) and for Loom's layered mappings (`loom:mappings`). Under a full release matrix Central answered some of
  those with HTTP 429 and the cell failed. Central is now skipped for every group that has its own repository, whichever
  plugin declared it, and no remote repository is asked for the two groups that exist only in Loom's cache.
- This build resolves plugin markers from the Gradle plugin portal before Maven Central.

## [0.6.1] - 2026-12-24

### Fixed

- `legacyItemModels` now also covers 1.21.1 and 1.21.3. Item definitions (`items/<id>.json`) only exist from 1.21.4, so
  on those two lines every block item without a `models/item/<id>.json` of its own showed the missing model.

## [0.6.0] - 2026-12-17

### Fixed

- Forge 1.21 and newer: the jar and the jarJar release jar now carry the `MixinConfigs` manifest attribute for every
  config in `mixinConfigs`. Forge reads mixin configs only from that attribute (the `[[mixins]]` tables in mods.toml
  are NeoForge's), so until now no Nero mixin was applied on Forge 1.21+. Forge 1.20.6 is unchanged: its Mixin 0.8.5
  cannot read the configs' JAVA_21 compatibility level.

## [0.5.0] - 2026-12-14

### Changed

- Plugin updates: Stonecutter 0.10.1, Fabric Loom and Loom Remap 1.20.2, ForgeGradle 7.0.42, Renamer 1.2.0
  (ModDevGradle 2.0.150, JarJar 0.2.3 and foojay 1.0.0 are already the newest).
- Library defaults: Sentry 8.68.0 (`sentryVersion`), ecj 3.47.0 (`ecjVersion`), Forge EventBus validator 7.0.7.
- Gradle wrapper 9.9.4.

## [0.4.0] - 2026-12-10

### Changed

- The main target (Stonecutter's reset point) now defaults to the newest line in `mc_versions` instead of 26.2;
  every older line is a backport. A mod whose sources are still in the 26.2 state must set
  `neroland.vcsVersion=26.2` in `gradle.properties` when it moves to this version, or switch its sources first.
- A build whose main target is not the newest line logs a warning naming the switch to run;
  `-Pneroland.requireNewestMain=true` turns it into a failure.

## [0.3.1] - 2026-12-10

### Fixed

- A mod whose `mc_versions` has no 26.2 line could not be configured: the settings plugin handed Stonecutter the
  fixed reset point 26.2 while it was applied, before the mod's `neroland { vcsVersion = ... }` block ran
  ("VCS project '26.2' doesn't match any registered subproject"). The reset point is now the `neroland.vcsVersion`
  Gradle property when set, else 26.2 when the mod builds that line, else the last entry of `mc_versions`. Every
  existing mod builds 26.2, so its reset point is unchanged.

## [0.3.0] - 2026-12-08

### Changed

- The NeoForge and Forge branches of the version tree now hold exactly the `mc_versions` lines that pin that loader
  (`neo_version_<mc>`, `forge_version_<mc>`) instead of a fixed exclusion list. The result is the same for every
  existing line (NeoForge from 1.20.2, Forge without 1.20.5), and a line a loader has not released yet, such as
  Forge for Minecraft 26.4, is left out until its property is added.
- Plugin updates: ModDevGradle 2.0.150, Fabric Loom and Loom Remap 1.19.7 (needs Gradle 9.8 or later), ForgeGradle
  7.0.41.

## [0.2.1] - 2026-12-05

### Fixed

- Forge nodes asked Maven Central for every Neroland Core and sibling artifact. They read those through an Ivy
  repository with artifact-only metadata, and Gradle keeps looking in later repositories for a module with real
  metadata, so an HTTP 429 from Central failed the build even though GitHub Packages had the jar (NeroTrophies 0.5.0,
  Forge 1.21.3). `mavenCentral()`, the Fabric, NeoForge and Forge mavens and BlameJared now exclude `za.co.neroland.*`
  (`CentralMirror.NERO_GROUP`); Neroland artifacts resolve only from mavenLocal and GitHub Packages.

## [0.2.0] - 2026-12-03

### Fixed

- Fabric nodes on obfuscated lines requested `jei-<mc>-common-api-intermediary`, which JEI publishes only for 1.20.1
  (from 15.18.0.78), 1.21.1 (from 19.16.5.187), 1.21.5 (from 21.3.0.17) and 1.21.7-1.21.11, so 1.20, 1.20.2, 1.20.4,
  1.20.6 and 1.21.4 failed to resolve unless the mod set `jei_fabric_<mc>=false`. The Fabric convention now picks the
  JEI artifacts from a per-line table (`JeiFabric`, checked against `maven.blamejared.com`):
  - lines with the intermediary common API keep the 0.1.x dependencies;
  - lines with Fabric jars but no intermediary API compile against the Mojang-named `common-api` and take
    `fabric-api` / `fabric` through Loom's remap without their transitive (Mojang-named) modules;
  - lines or versions with no Fabric JEI build (1.21.4, 1.21.5 before 21.3.0.17) get the common API only;
  - lines where JEI publishes nothing (1.20.3, 1.20.5, 1.21.2, 1.21.3, 1.21.6) skip JEI with a log line.

  `jei_fabric_<mc>=false` still forces the common API only; mods no longer need it as a workaround.

### Added

- Google's Maven Central mirror (`https://maven-central.storage-download.googleapis.com/maven2/`) ahead of
  `mavenCentral()` in the project repositories of every node (controller), the Forge node's repositories, the
  settings plugin's `pluginManagement` repositories and this repository's own build, because Central returns HTTP 429
  to parallel matrix builds. Central stays as the fallback. The mirror is releases-only and skips groups that are never
  on Central (`CentralMirror.NON_CENTRAL_GROUPS`). Turn it off with `neroland.centralMirror=false`.
- The settings plugin is resolved before it can add repositories, so the mirror reaches the plugins' own
  dependencies only if a mod adds it to its `settings.gradle.kts` `pluginManagement` block; the README shows the
  snippet.

## [0.1.1] - 2026-12-02

### Fixed

- Forge 1.20-1.20.4 nodes of a mod with no mixins (`mixinConfigs = emptyList()`) failed in `processResources`
  ("must provide at least one pattern to match"). Such a mod now also gets no refmap, no mixin mappings in the
  release-jar rename and no `MixinConfigs` manifest entry.

## [0.1.0] - 2026-12-02

### Added

- `za.co.neroland.settings`: foojay, Stonecutter, the version tree from `mc_versions` (NeoForge without 1.20 and
  1.20.1, Forge without 1.20.5), Kotlin controller, `build.gradle.kts` central script, `neroland { vcsVersion }`.
  Pins Stonecutter 0.10, ModDevGradle 2.0.148, Fabric Loom 1.18.4, ForgeGradle 7.0.40, JarJar 0.2.3,
  Renamer 1.1.8 and foojay 1.0.0 for every mod.
- `za.co.neroland.controller`: the shared root configuration taken from Neroland Core's `stonecutter.gradle.kts`.
- `za.co.neroland.neoforge`, `za.co.neroland.forge`, `za.co.neroland.fabric`: the loader node conventions taken
  from Neroland Core's loader scripts, plus the options NeroTech needed (Core and sibling dependencies, tests on
  every loader, the wiki bundle, recipe transforms, per-version access transformer and access widener).
- The `neroland { }` extension (defaults equal Neroland Core's behaviour) and `nerolandNode` on every node.
- Maven publication to GitHub Packages and Maven Local; Build and Publish workflows.

### Changed (compared with the per-repo scripts these plugins replace)

- Minecraft range ceiling: without `mc_ceiling_<mc>`, every loader now bounds a cell at the next minor line
  (26.1.2 -> `<26.2`, 26.3 -> `<26.4`). Scripts that fell back to `[mc,)` / `>=mc` (NeroTech) now get a ceiling,
  and the floor honours `mc_floor_<mc>` there too.
- Fabric `java_version` is the node's Java release, so 26.x manifests require Java `>=25` (Core wrote 21).
  Fabric also gets the `minecraft_requirement` token.
- Forge: the jar-in-jar Sentry is the same version as the compile dependency (`sentryVersion`); NeroTech bundled
  8.45.0 while compiling against 8.64.0.
- Forge: the `forge_version_range` token (`[<build>,)`) is always provided, so every template can floor the
  Forge dependency at the compiled build. Templates that use `forge_loader_version_range` for the forge
  dependency keep working, but should switch.
- NeoForge: an `optional_dependency` token alongside `required_dependency`.
- 1.20.x `pack.mcmeta` is rewritten as JSON (`description`, `pack_format`, `supported_formats`), the form
  NeroTech used. Core's 1.20.x `pack.mcmeta` changes from its line-filtered pretty form to compact JSON with the
  same values.
- 1.20.x plural datapack folders include `structure` -> `structures` (Core omitted it).
- Legacy rename: the `ResourceLocation.fromNamespaceAndPath/parse/withDefaultNamespace` rule allows whitespace
  before the `.` (NeroTech's form), so chained calls across lines are rewritten too.
- Neroland Core's rename baseline applies to every mod before the mod's own `rename(...)` entries, so mods gain
  any Core rule they lacked (NeroTech: the spawn-placement renames).
- `ecjCheck` uses a pinned `org.eclipse.jdt:ecj:3.46.100` instead of `+`, and passes the sources through an
  @argfile built from the source set, so source-set excludes now apply to the analysis.

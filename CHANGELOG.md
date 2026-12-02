# Changelog

All notable changes to the Neroland convention plugins. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org/).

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

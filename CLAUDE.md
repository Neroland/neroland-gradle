# Project context for AI coding agents — neroland-gradle

> `CLAUDE.md` and `AGENTS.md` are kept byte-identical; update both together.

- Shared Gradle convention plugins for the Neroland mods (Kotlin DSL precompiled script plugins under
  `src/main/kotlin`, helpers in `za.co.neroland.gradle`). The repository is public.
- Plugin ids: `za.co.neroland.settings`, `.controller`, `.neoforge`, `.forge`, `.fabric`. Per-mod settings live in
  `NerolandExtension` (`neroland { }`); every default must equal Neroland Core's behaviour.
- A change that alters a mod's build output is a behaviour change: list it in `CHANGELOG.md` and bump `version`.
- Build: `./gradlew build publishToMavenLocal` (JDK 25). Verify a change by building a mod's cells against the
  local publication and comparing the jars.
- Never commit, tag or push; the developer reviews and commits. Keep personal data and machine-specific absolute
  paths out of every file. Kotlin block comments nest: never write `/*` inside a KDoc.

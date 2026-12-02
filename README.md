# RIFT + Obsidian Legion (one mod)

Single Fabric mod, id `riftlegion`, that contains both former mods:
- RIFT (adaptive PvP combat AI), package `dev.rift`, entity `rift:rift`
- Obsidian Legion (obsidian soldiers that challenge RIFT), package `dev.legion`, entity `legion:soldier`

Registry ids and asset namespaces (`rift`, `legion`) are unchanged, so commands (`/rift ...`, `/legion ...`), textures,
and Legion's lookup of RIFT by id `rift:rift` all work as before. fabric.mod.json lists both mods' entrypoints.

Layout (standard Gradle):
  src/main/java       all code (dev/rift, dev/legion)
  src/main/resources  fabric.mod.json, assets/rift, assets/legion
  tests/rift, tests/legion  pure-Java tests (see tests/rift/RUN.txt, docs/LEGION-README.md)
  docs/               both mods' notes

Status: pure-Java tests for both halves pass (run ./run-tests.sh). The Minecraft-side code (entities, renderers, commands) has NOT been compiled or run; see docs/REPORT-pass20.md. Gradle files exist but are unverified.

# Obsidian Legion (core only, pass 1)
Separate from RIFT: no RIFT classes are imported, and RIFT does not depend on this.

DONE and unit tested (plain Java, package dev.legion; pass 2 adds ChallengeRunner: deployment gate, seeded roster, end rules, BattleReport from arena reports): army size validation (20..1000), squad/commander/class/tier/role roster
(128 -> 16 squads of 8), six formations, staggered-think helper, measured-load deployment gate, battle report classification,
tier profiles that are weaker than a RIFT reference on every axis.

NOT DONE: the Fabric mod shell (fabric.mod.json, entrypoints), soldier entity, humanoid model/renderer/animations, textures,
the combat AI for each class, squad tactics in-world, /legion commands, RIFT challenge runner, config, JAR build.
Nothing here has been run in Minecraft, and no claim is made about 1,000 soldiers running smoothly.

Run tests:
  mkdir out; javac -d out src/dev/legion/*.java tests/LegionTest.java tests/ChallengeTest.java && java -cp out LegionTest && java -cp out ChallengeTest


## Pass 3: Minecraft shell (WRITTEN, never compiled, never run)
- fabric.mod.json, mod/dev/legion/**: LegionMod (registers legion:soldier), LegionSoldier (melee only, 20 health, full netherite armor and netherite sword, gear never drops), LegionModel / LegionSoldierRenderer / LegionClient (vanilla humanoid pipeline, same as RIFT), LegionCommand (/legion challenge [size], stop, status) with an in-world Arena for ChallengeRunner.
- Skins: assets/legion/textures/entity/commander.png (black and white, your Armor_Dark skin) for Commanders, soldier.png (your Dark_Knight skin) for every other soldier.
- Source layout: pure code in src/, Minecraft code in mod/. Compile both into one jar when you build.
- RIFT is found by registry id rift:rift and by reflection (getTotemReserve); no RIFT classes are imported. The Arena points RIFT at the nearest soldier every 10 ticks if it has no target, which RIFT's own goals may override.

NOT DONE: class-specific behaviour (every class fights as melee infantry), squad tactics, formations during battle, tier reaction/aim (tier changes nothing in the world yet), config, build files.
Unverified API: NearestAttackableTargetGoal predicate constructor, SynchedEntityData.defineId, Permissions.COMMANDS_GAMEMASTER, getAverageTickTimeNanos, Level.getHeight(Heightmap, x, z).

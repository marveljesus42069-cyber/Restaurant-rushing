# RIFT pass 20 report
Environment had no access to Fabric/Mojang/Maven, so NOTHING here was compiled against Minecraft and nothing ran in game.
States: IMPLEMENTED (code written), COMPILED (against Minecraft), UNIT-TESTED (plain Java), IN-GAME-TESTED.

| Area | Item | State | Evidence |
|---|---|---|---|
| Build | Gradle (Loom) files | IMPLEMENTED, unverified | build.gradle, settings.gradle, gradle.properties; versions are placeholders |
| Build | Compile, JAR, build log | NOT DONE | no network |
| Rules | Spear removed from RIFT | IMPLEMENTED | grep finds only the old-save fallback; SwapPlannerTest passes |
| AUTO | RiftBrain (rank, counters, hysteresis, measured performance) | UNIT-TESTED | PlayTest |
| AUTO | Brain wired into bot (gates, opt-in) | IMPLEMENTED (parses with javac) | RiftCombatBot.tickBrain / autoAllows |
| SWORD | RiftSwordPlay routines | UNIT-TESTED | PlayTest; not wired (input path) |
| AXE | Outcome classifier | UNIT-TESTED + IMPLEMENTED in doHurtTarget | PlayTest; shield cooldown API unverified |
| AXE | Bait->punish, follow-ups | UNIT-TESTED | not wired |
| CART | Method choice + defense | UNIT-TESTED | not wired; blast formula ASSUMED |
| CRYSTAL | Follow-ups, detonation, denial, obsidian protection | UNIT-TESTED | not wired |
| Tournament | Round robin (10 specialist pairs + 5 vs AUTO = 15) | UNIT-TESTED | scheduler/stats only; no in-world runner, results in the test are synthetic |
| MACE | Wind-charge-as-item, pearl landing, elytra preservation, one-tick stun slam, learning | NOT DONE | |
| Survival | Real inventory / RiftTotemController swap, anchor vanilla routine (accessor), gapple/pearl/fire/armor audit | NOT DONE | |
| Cart | Insta bow + Flint&Steel+crossbow compile/verify | NOT DONE (needs compile) | |
| Training | Per-mode training suites, genomes wired | NOT DONE | |

Note on "all 15 pairs": 5 specialists give 10 pairs; with the 5 specialist-vs-AUTO matchups that is 15.

## Checks you must run in game (after it compiles)
1. `gradle build`, then fix compile errors (first the API list from the task).
2. Axe vs a blocking player: counters show SHIELD_DISABLED once, then HIT_SHIELD on a shield already on cooldown. If the cooldown API call fails to compile or always returns 0, fix shieldCooldownOf.
3. AUTO with and without `-Drift.brain=true` in the lab: compare win rate; only then consider making the gates the default.
4. Stun slam: axe disables shield, mace lands within 14 ticks (measure the real window).
5. TNT minecart explosion power/radius at rest and at speed, to replace the ASSUMED formula in RiftCartPlan.
6. Sprint reset / W-tap on a mob attacker: confirm it matches player behaviour before wiring RiftSwordPlay.

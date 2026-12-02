# Changelog (overhaul pass 1)
## Added (pure Java, unit tested)
- `RiftTournament`: seeded stratified candidate generation, mode-specific genomes, exact trial counts, baseline opponent archetypes (aggressive, defensive, explosive, movement, adaptive), 4 arena layouts, role-separated stats, consistency-adjusted rating, balanced cross-mode finals, finals-based champion, versioned persistence.
- `RiftOpponentProfile`: decayed, confidence-weighted behaviour model (strafe direction, flip-after-hit, shield habits, bait, pearls, crystals, mace launches) with serialisation.
- `RiftCombatMath`: vanilla explosion/armor/enchant/difficulty formulas, trade evaluation, mace smash gate, mace bonus tiers, fall damage, arc estimates.
- `RiftTactics`: survival-first priority arbiter, AUTO specialist scoring, hysteresis against weapon-switch loops, combo planner that only advances on confirmed steps and aborts on failure, timeout or low health.
## Changed (Minecraft-facing, NOT compiled)
- `RiftStrategyLab` is now a thin facade; configurable via -Drift.candidates / -Drift.trials / -Drift.seed (defaults 40 / 3 / 1337).
- `RiftLabRunner` uses the new schedule, builds and cleans up terrain layouts, records draws, avoids infinite retry if a bot vanishes.
- `RiftCombatBot`: AUTO isolation in lab; Genome type retargeted; removed invented mace Slowness; anchor charging via vanilla routine; Flame arrow via vanilla mob-arrow path.
## Not done
See docs/AUDIT.md "Still simulated or unverified" and docs/CHECKLIST.md.

# Changelog (pass 2)
Added (pure Java, unit tested): RiftLatency (avg/median/p95/max in ms and ticks, tournament speed bonus that never rewards failure), RiftSubTickEngine (worker thread over immutable snapshots, bounded priority queue, stale/duplicate cancellation, server-thread drain, metrics), RiftTotemController (pop detection, immediate swap order, shield/totem hysteresis, failure cap, vanilla pop simulation for sequence safety), RiftQuadAnchor (four tracked slots, placement/charge/detonation driven only by world reports, spacing for damage immunity, abort rules, expected-damage comparison for 1-4 anchors), RiftFairness (reach, line of sight, cooldown, observability, vanilla-attribute gates).
Measured: the worker thread ran ~1000 evaluations/s at a 1 ms interval in the test sandbox with ~0.002 ms average compute on a trivial decider. That is NOT a measurement of real RIFT decisions.

# Changelog (pass 3)
- RiftCombatBot: finite totem reserve via equipTotemFromReserve(); all five conjuring sites replaced; reserve persisted and reset per lab match. Written, not compiled.

# Changelog (pass 4)
- RiftCombatBot.tickQuadAnchor: the bot now runs the quadruple anchor through RiftQuadAnchor. One action per tick (place, charge, detonate), all outcomes reported from the real block state, a finite Glowstone reserve (-Drift.glowstone, default 8, one unit per charge, saved to NBT, reset per lab match), a trade-value gate before starting, abort with cleanup, ~10 tick spacing between detonations, 220 tick cooldown. Written, not compiled.
- Unverified API calls to check on build: Level.isUnobstructed(BlockState, BlockPos, CollisionContext), ClipContext constructor, RespawnAnchorBlock.charge, Attributes.ARMOR_TOUGHNESS, Level.getDifficulty().getId().

# Changelog (pass 5)
- RiftQuadAnchor now streams: detonate-if-ready > charge > place, one world action per tick. First blast fires ~2 ticks after the plan (was ~9); the last fires at tick 32 (was ~39). Remaining time is the vanilla damage-immunity spacing (10 ticks per blast), which cannot be shortened without wasting the blasts. Movement speed and attributes were not touched. Tested in plain Java.

# Changelog (pass 6)
- RiftCombatBot.doHurtTarget now refuses any melee hit that lacks real reach (nearest point of the target hitbox, 3.0 blocks; 4.5 assumed for the spear, unverified), line of sight, or a recovered attack cooldown (>= 90% charge using vanilla attack speeds: sword 1.6, axe 1.0, mace 0.6, spear 1.1 assumed). Written, not compiled; gate logic TESTED in plain Java.
- Speed comes only from decision and execution latency (sub-tick engine, auto-totem, pipelined anchors), never from attribute boosts.

# Changelog (pass 6)
- RiftDiagnostics (shared RiftLatency). The bot now records: whole-tick processing time (DECISION), totem replacement time on a pop (TOTEM_REPLACE, ticks 0 when replaced inside the hit), and plan-to-first-blast ticks for the quad anchor (ANCHOR_RESPONSE).
- /rift latency prints server TPS and the measured stats. Written, not compiled (uses MinecraftServer.getAverageTickTimeNanos, unverified on 26.2).
- Vanilla guard already present in doHurtTarget (reach, line of sight, attack cooldown) was kept; speed gains come only from earlier decisions and fewer idle ticks, never from bypassing those gates.

# Changelog (pass 7)
- RiftQuadAnchor fast profile (default in the bot): place+charge in one tick, detonate the next, x4 = 8 ticks (blasts at ticks 1,3,5,7). Settings: -Drift.anchorSpacing (default 2; 10 = strict full-damage spacing) and -Drift.anchorFast (default true; false = one world action per tick). Tested in plain Java; bot code not compiled.
- Caveats: place+charge in one tick is two interactions in one tick, more than a vanilla client sends. Blasts 2 ticks apart fall inside vanilla damage immunity, so later blasts probably add only the difference over the earlier ones; needs an in-game damage measurement.

# Changelog (pass 8)
- Insta Cart now uses a real bow draw: the bot holds the Flame Bow, calls startUsingItem (vanilla draw state), keeps aiming at the rail, and releases only after the draw time (genome bowReleaseTicks, arrow power from the vanilla curve, gravity lift added). The TNT minecart is placed at release, the arrow comes from the vanilla mob-arrow path with Flame from the bow, and a confirmation stage checks the cart is really gone (hit) or removes it after 40 ticks (miss). Hit/miss counters are logged. Aborts without firing if the setup breaks mid-draw. Written, not compiled.
- Unverified: startUsingItem/stopUsingItem on a mob, ProjectileUtil.getMobArrow, and whether a TNT minecart entity reports isAlive()==false after exploding (expected).

# Changelog (pass 9)
- New pure modules, 41 unit tests: RiftCrit, RiftItemUse, RiftXbowCart, RiftCobweb.
- RiftCombatBot: Xbow Cart now runs RiftXbowCart (real crossbow draw and release, Flint and Steel through UseOnContext with a counted fallback, cart placement, fire through the flame, blast confirmed from the cart entity). The hand-written charged projectile and the setBlock fire are gone.
- RiftCombatBot: tickCobweb (finite supply, real BlockItem placement, confirmed from block state) and tickCrit (vanilla crit rule, sprint drop, crit jump timed to the attack cooldown, jump reset on hit). doHurtTarget applies x1.5 only when the vanilla crit rule holds, then restores the attack value. The old random hop now yields to the crit system's cooldown.
- Counters for measurement: meleeHits, critHits, jumpResets, critJumps, flintRealUses, flintFallbackUses, getCobwebSupply().
- Not compiled against Minecraft. Pure Java suites all pass: Upgrade 41, Aerial, Tournament, Brain, Systems.

## Pass 10
- Added RiftSwitchGovernor + SwitchGovernorTest (16 checks pass); wired into RiftCombatBot.applyWeaponAuthority; /rift latency now prints switch counters.
- Not done yet: real inventory model, universal action arbiter, combo planner, movement controller, training lab per mechanic.

## Pass 11
- RiftSupplies + SuppliesTest; wind-charge launch, aerial wind charge and TNT minecart placement now consume real finite supply.
- Supply defaults raised to published kit sizes (docs/KITS.md): totems 14, glowstone 128, wind charges 128, minecarts 19, pearls 64.

## Pass 12
- RiftCrystalCombo + CrystalComboTest; tickCrystalCombo implemented; cobweb equip fixed; Weapon enum gains COBWEB/OBSIDIAN/END_CRYSTAL; undefined-method calls removed.

## Pass 13
- RiftSwapPlanner + SwapPlannerTest (16 checks). doHurtTarget uses it; old attributeSwapFor removed; stun-slam window added; spear joins the swap kit.

## Pass 9 - real items, real attacks, faster crystals
- Respawn Anchors are now placed through the real BlockItem.place path (placeAnchorItem), not setBlockAndUpdate. WRITTEN, not compiled.
- Crystal hit now goes through doHurtTarget (reach, line of sight and attack cooldown gate, then vanilla damage), not a direct hurtServer call. WRITTEN, not compiled.
- Removed the 8+ block remote crystal pop (it had no legal reach).
- Crystal combo resolves equip -> place obsidian -> place crystal -> hit in the same tick (up to 4 orders per tick); cooldowns 12/40 -> 4/16 ticks.
- Still NOT real: obsidian, crystals, anchors and glowstone are counters, not inventory stacks (a mob has no player inventory); anchor detonation still uses level().explode with the bad-respawn damage source, not the private vanilla RespawnAnchorBlock routine.
- Movement/walking untouched. Not run in Minecraft; no Gradle build here (no network), so no JAR.

## Pass 10 - anchor smarts (vanilla)
- Anchor exposure now uses vanilla's getSeenPercent grid over the victim's box (was one ray to mid-body). WRITTEN, not compiled.
- Planner knows damage rises as the anchor gets level with the target's feet: candidates cover feet level and one block up/down, plus a small level tie-break in slot scoring. Tests pass (plain Java).
- Damage is still 100% vanilla; nothing added.

## Pass 11 - smarter crystals (vanilla)
- Crystal base is now the best of ~50 spots scored with vanilla numbers (distance, getSeenPercent exposure for both sides, armor, enemy motion at blast time) instead of one fixed spot. WRITTEN, not compiled.
- Self exposure is measured, not assumed 1.0. Search is gated by RiftCrystalCombo.ready() and runs every other tick.
- Not measured: no in-game benchmark exists, so "10x" is not a number I can claim.

## Pass 12 - one crystal per tick
- Combo cooldown after a blast is 0. The obsidian base survives the blast and is reused, so each cycle is: equip crystal, place, hit, confirm, all in one tick, restart the next tick.
- Hitting an End Crystal skips the swing-cooldown requirement (vanilla breaks a crystal on any hit); reach and line of sight still gate it. The self-damage floor and trade check still run every cycle, so it stops when a blast is not worth it.
- Limits: needs crystals in supply (counter), no real stack. Not run in game: the weapon-switch governor may throttle per-tick equips; check the first in-game test.

## Pass 13 - auto totem
- Totem is now always held in the offhand while the finite reserve has one (no more shield swap at health >= 11). Pre-hit equip on lethal-sized damage and the same-tick re-equip after a pop (hurtServer) were already there and are unchanged. Reserve empty -> shield fallback.
- RiftTotemController is still not wired (the bot's own logic does the job); real inventory-slot swap still NOT DONE. WRITTEN, not compiled.

## Pass 14 - spear game mode removed
- /rift mode no longer lists or accepts spear; tournament modes, spear genome and AUTO's spear specialist pick are gone; saved style "spear" loads as AUTO.
- The spear ITEM stays in the melee swap kit (RiftSwapPlanner, doHurtTarget) - only the game mode was removed. Tests pass (plain Java); not compiled against Minecraft.

## Pass 15 - no spear item either
- RIFT no longer uses a spear at all: the swap planner is told hasSpear=false, and a stray SPEAR weapon request falls back to the sword. The enum value and planner code remain as dead code.
- The all-modes specialist overhaul (docs: ALL GAME MODES spec) is NOT finished; see the status table in the chat reply. Nothing here is compiled against Minecraft or run in game.

## Pass 16 - MACE: real jump launch + rockets
- New RiftWindLaunch state machine (+ WindLaunchTest, 9 checks): jump, throw a Wind Charge at the feet near the top of the jump, confirm the burst from the world's reported velocity gain, measure the real launch height until landing, count failures honestly, never bypass the 10-tick use cooldown. Wired into RiftCombatBot.tickWindChargeLaunch (needs 12 blocks of headroom). Stats via windLaunchStats(): attempts, bursts, failures, last/best/average height. WRITTEN, not compiled. The ~11 block figure is a reference, not something measured here.
- Rocket use while gliding: real FireworkRocketEntity attached to RIFT, finite supply (-Drift.rockets, default 64), 30-tick gap, only when slow and far from the target. WRITTEN, constructor shape UNVERIFIED.
- Still NOT done for MACE: Wind Charge cancel, wind-charge-to-elytra-to-rocket chaining decisions, chained smashes, elytra preservation/pearl recovery, one-tick stun slam verification, opponent counterplay. The existing aerial code still nudges horizontal velocity (not vanilla-pure) and the wind charge is spawned as an entity, not used from an item.

## Pass 17 - MACE: chained smashes + unsafe-dive guard
- RiftAerial: confirmSmash(hit) takes the REAL result of doHurtTarget; chain only after a confirmed hit, when the bot says it is safe (Wind Charge left, headroom, totem), health >= 14, max 3 in a row; chain re-arm cooldown 20 ticks vs 100 normally. A miss is counted as a miss.
- FALL phase aborts a dive whose miss would cost too much health (RiftCombatMath.smashValue, vanilla fall damage, 60% hit guess).
- ChainTest (5 checks) passes in plain Java. Wired into tickAerial. WRITTEN, not compiled; never run in game.
- Still NOT done for MACE: Wind Charge cancel, one-tick stun slam verification, elytra preservation/pearl recovery, opponent counterplay, de-nudging the horizontal steer.

## Pass 18 - MACE finish
- Wind Charge cancel: RiftWindCancel (+WindCancelTest, 10 checks) decides from enemy mace/dive/range/use-cooldown; bot throws a real charge at the predicted point and judges the result ONLY from the enemy's velocity change 4 ticks later (unchanged = recorded wasted). Stats: windCancelStats(). WRITTEN, not compiled.
- Stun slam verification: the stun-slam window now opens only if the victim is really no longer blocking after the axe hit.
- Real inputs: the aerial horizontal steer and the launch push no longer write velocity; they use sprint/forward input (setZza). Walking/dodge code elsewhere still writes velocity (left alone on request).
- Emergency flight: a long fall that would nearly kill RIFT deploys the real glide.
- Mace spec items still NOT done or not verified: Wind Charge is spawned as an entity (not an item use), pearl-based landing recovery, opponent-specific counterplay learning for mace, one-tick stun-slam timing (planner exists, never measured), no in-game test for any of it; no compiled build or JAR.

## Pass 19 (build attempt)
- Added settings.gradle, gradle.properties, build.gradle (Fabric Loom) and run-tests.sh. Gradle files are IMPLEMENTED but UNVERIFIED: the session had no access to maven.fabricmc.net, Mojang, Maven Central or the Gradle plugin portal, so Step 0 (compile against Minecraft, fix API errors, produce the JAR) was NOT done. Loom/Fabric API versions and the Java level (25 assumed for 26.x) must be set from fabricmc.net/develop.
- run-tests.sh builds only classes with no Minecraft imports (RiftStrategyLab is excluded) and runs every test: 14 suites (12 RIFT, 2 Legion) PASS.
- dev.legion and fabric.mod.json were not touched.

## Pass 20
- SPEAR removed everywhere in RIFT: RiftSwapPlanner (Pick.SPEAR, SPEAR_BASE, SPEAR_REACH, hasSpear), RiftFairness, RiftWeaponAuthority, RiftTactics (haveSpear, Action.SPEAR, spear score), RiftCombatBot (kitSpear, createLungeSpear, spearCombo* fields, Weapon.SPEAR cases). Only the old-save fallback (`"spear"` style -> AUTO) remains. SwapPlannerTest updated.
- New pure-Java modules, all in tests/rift/PlayTest.java (67 checks, pass): RiftBrain (AUTO ranking from measured performance + counters + hysteresis), RiftSwordPlay (W-tap, S-tap, sprint reset, block-hit, jump crit, jump reset, combo preservation, knockback follow-up), RiftAxePlay (HIT_SHIELD / SHIELD_DISABLED / HIT_UNSHIELDED classifier, bait->punish, follow-ups), RiftRoundRobin (15 matchups, equal trials, alternating sides, AUTO kept out of the specialist ranking), RiftCartPlan (Insta-bow vs crossbow choice, cart defense), RiftFollowUp (crystal->sword/anchor, predictive detonation, crystal denial, obsidian protection, mace->sword).
- Bugs found by the new tests and fixed: brain hold timer never started on the first pick; round-robin lost the b-side's mechanic/resource counters; brain shield counter was too weak against the sword's base score.
- RiftCombatBot (WRITTEN, never compiled; syntax-checked with javac only): tickBrain builds a RiftTactics.Situation from world state and runs RiftBrain every 5 ticks; autoAllows() gates crystal/anchor, cart/cobweb and the three mace systems. Gates are OPT-IN (-Drift.brain=true); by default AUTO still runs every system. Reason: the scores are untuned and would probably starve crystal/mace in AUTO. Systems mid-sequence are never cut off by a brain switch. Per-specialist damage is reported back to the brain as FightReports.
- RiftCombatBot.doHurtTarget: axe hits are classified with RiftAxePlay from before/after observations (health, blocking, shield item cooldown). The stun-slam window opens on SHIELD_DISABLED, or (for victims with no item cooldowns) on blocking -> not blocking, same as before. Counters via getAxeOutcomeCount().
- NOT wired: RiftSwordPlay (needs the input path; walking/movement code is out of scope), RiftCartPlan, RiftFollowUp, RiftRoundRobin (needs a lab runner), RiftOpponentProfile into the fight goal, mode genomes.

## Pass 21 (vanilla audit)
- Audit of RiftCombatBot for non-vanilla world writes (grep for setDeltaMovement, teleport, setPos, explode, hurt, setHealth, invulnerability, attribute writes). No teleport, no direct damage, no health writes, no invulnerability. Movement speed is the vanilla 0.10 base, attack damage the vanilla fist 1.0, crit is the vanilla x1.5 rule applied to a real hit.
- Removed every remaining free-velocity write (setDeltaMovement): pearl-combo dash, mace hop (was y = 0.42), projectile dodge sidestep, crystal-threat evade. Each is now real mob input: MoveControl.setWantedPosition (+ sprint) and JumpControl.jump(). WRITTEN, never compiled; the exact feel (distance covered, jump timing) must be checked in game. The dodge and evade changes touch movement behaviour on purpose, because a velocity impulse is free velocity under the hard rules.
- Still NOT vanilla-exact (listed, not fixed): anchor detonation still calls level().explode (same arguments as vanilla's private RespawnAnchorBlock.explode except the source entity and the water-aware calculator; an accessor mixin was NOT added because a wrong signature would crash mod loading and nothing can be compiled here); wind charge, ender pearl, arrow and TNT minecart are spawned entities (a mob cannot call ItemStack.use, so the equivalent is spawning the same projectile with supply and the 10-tick cooldown tracked by RIFT); items are counters, not inventory stacks; totem refill is a counter-to-offhand swap.

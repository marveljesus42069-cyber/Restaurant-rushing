# RIFT source audit (what was actually found)

Scope: all 11 files of rift-src-fixed. No build files were present, so nothing here was compiled against Minecraft 26.2.

## Confirmed problems (found by reading the code)
| Area | Finding | Status now |
|---|---|---|
| Tournament | Lab runner recorded BOTH fighters, so the sparring partner (and, for candidate 0, the next pending candidate) got extra fights | Fixed (RiftTournament: opponents are fixed baseline archetypes, trials hard-capped) |
| Tournament | AUTO in a lab match was replaced by `fusedFor(...)` (champion blend), so the candidate under test was never tested as itself | Fixed (bot uses the lab genome as-is when `labGenome != null`) |
| Tournament | Finals stopped at a total-fights threshold; finalists could finish with different match counts; champion = weighted average of genome numbers | Fixed (balanced schedule, champion chosen from finals ratings) |
| Tournament | Live fights vs players were recorded as candidate trials | Fixed (live play no longer records) |
| Tournament | Every mode shared the same 8 generic genes | Fixed (mode-specific parameters per mode) |
| Tournament | No seed, no layouts, no draws, no variance handling | Fixed (seeded; 4 terrain layouts; draw tracking; consistency-adjusted rating) |
| Mace | `doHurtTarget` added an invented Slowness effect on falling mace hits | Removed |
| Anchor | Charge set by writing the CHARGE block property directly | Changed to vanilla `RespawnAnchorBlock.charge`, with state verification (UNVERIFIED API) |
| Insta Cart | Arrow created manually and `igniteForSeconds(5)` called on it (fake Flame) | Changed to vanilla mob-arrow path from the Flame Bow stack (UNVERIFIED API) |

## Still simulated or unverified (NOT fixed)
- Insta Cart: the arrow is spawned instantly; there is no real bow draw/release timing. A mob cannot call `BowItem.releaseUsing` (it requires a Player), so a true draw needs a hold-and-release state machine that has not been written.
- Xbow Cart: the fire block is placed with `setBlockAndUpdate`, not a Flint and Steel use. The crossbow is "loaded" by writing CHARGED_PROJECTILES.
- Anchor detonation: removes the block, then calls `level().explode(... badRespawnPointExplosion, power 5 ...)`. The explosion math is vanilla, but this is not the anchor block's own explode routine.
- Spear/Spear-mace combo and several mace/pearl moves use direct `setDeltaMovement` writes (lines ~1309-1392 in the original numbering). Lunge is not driven by a real spear jab.
- Crystal placement spawns the End Crystal entity directly instead of using an item placement.
- Not audited line by line: the 2,000-line `AdaptiveFightGoal`, pearl logic, and `tickAerial`. Treat them as unreviewed.

## Added finding (pass 3)
- Totems were conjured from nothing: five places did `setItemSlot(OFFHAND, new ItemStack(TOTEM_OF_UNDYING))`, so RIFT had an unlimited supply. That is a hidden advantage and contradicts "never duplicate items". Fixed: a finite reserve (-Drift.totems, default 4, saved to NBT, reset identically for every lab fighter). A totem swapped back to the shield returns to the reserve; a popped totem is gone.

## Added finding (pass 4)
- The old anchor routine placed all four anchors in one tick, charged each to 4 from an unlimited Glowstone supply, and detonated them 2 ticks apart (inside the damage-immunity window, so the blasts did not stack). Replaced by the RiftQuadAnchor state machine (see CHANGELOG).

## Added finding (pass 6)
- Every melee hit went through `super.doHurtTarget` with no attack-cooldown check, so a mob could deal full damage as fast as its goal asked, faster than a player can. Movement speed attribute is 0.10, the same as a player, so walking speed is vanilla.

## Pass 10 (mechanical-mastery overhaul, slice 1)
Found by reading RiftCombatBot (2,457 lines) and the AI classes:
- All weapon changes already go through one choke point (`applyWeaponAuthority`, run every tick), but it had no guard: a combo or tactic request could replace a bow mid-draw or a crossbow mid-load, and several switches could land in one tick.
- Finite reserves exist only for totems (`rift.totems`) and glowstone (`rift.glowstone`). Weapon stacks come from a per-bot kit via `setItemSlot`; a finite model for Wind Charges, pearls, crystals, obsidian, anchors and minecarts was NOT found in the places read. Treat them as unverified.
- RiftCombatBot has no real inventory; "switch latency" is zero. A real item-slot model is still missing.
- Still true from earlier passes: no real bow draw/release (insta cart), no real Flint and Steel use (xbow cart), direct `setDeltaMovement` writes in some mace/spear/pearl moves, crystal entity spawned directly.

Changed this pass:
- NEW `RiftSwitchGovernor` (pure Java): blocks switching away from a bow/crossbow that is in use (survival may still preempt), one non-survival switch per tick, counts wasted A->B->A switches. Blocked requests are retried by the per-tick authority, not dropped.
- Wired into `applyWeaponAuthority`; counters shown in `/rift latency`.
- UNVERIFIED API: `LivingEntity#getTicksUsingItem` (used to cap a lock at 80 ticks so a stuck draw cannot pin the hand). Not compiled against Minecraft 26.2.

## Pass 11
- Wind Charges and TNT minecarts were unlimited (cooldown only). Now finite via `RiftSupplies` (defaults now 128 and 19, see docs/KITS.md; -Drift.windcharges, -Drift.carts), spent only after the entity/cart is really added to the world, reset identically per lab fighter, saved to NBT. With no wind charge left the aerial combo input reports "not available" instead of throwing.
- Pearls already use a finite counter (`capturedPearlCharges`); crystals/obsidian/anchors: anchors use the glowstone reserve, crystals and obsidian were NOT audited for finiteness yet.
- Not compiled against Minecraft 26.2; edits use only calls already present in the file.

## Pass 12 (found while starting the "10x" work)
- COMPILE BLOCKERS in the uploaded source: `tickCrystalCombo()`, `tickCrystalStunSlam()` and `tickSpearMaceCombo()` were CALLED but never defined anywhere, so RiftCombatBot could not compile as uploaded. Crystal mode therefore did nothing even in theory.
- BUG: the cobweb routine wrote the cobweb into the main hand directly, and `applyWeaponAuthority` (run later in the same tick) put the sword back, so the web could never be placed. Fixed: COBWEB, OBSIDIAN and END_CRYSTAL are now weapon-authority items requested at COMBO priority.
- Crystal PvP now exists for real: `RiftCrystalCombo` (pure state machine, 24 checks pass) + `tickCrystalCombo` in the entity. Obsidian placed with real `BlockItem.place`, End Crystal placed with real `useOn`, crystal hit with a real attack, vanilla explosion. Supplies finite (obsidian 192, crystals 320, saved to NBT, reset per lab fighter, spent only on confirmation). Refuses blasts that are a bad trade or would leave RIFT at 2 health or less. RIFT's own crystal is excluded from threat detection.
- REMOVED (never worked): the `tickCrystalStunSlam` call and the `tickSpearMaceCombo` call. Spear-to-mace follow-up and crystal-to-mace stun slam are NOT implemented.
- UNVERIFIED API (never compiled): `Items.END_CRYSTAL.useOn(DirectionalPlaceContext)`, `AABB.distanceToSqr(Vec3)`, `Entity.hurtServer`. Enemy explosion exposure is approximated by line of sight, self exposure assumed 1.0.
- A scan for other undeclared bare method calls found only vanilla inherited names, but only a real build can confirm the file compiles.

## Pass 13 (swaps)
Status of each requested technique after this pass (nothing run in Minecraft):
- Attribute swap: REWRITTEN. The old rule table ran AFTER the attack gate and used fixed rules. Now `RiftSwapPlanner` scores sword/axe/mace/spear by vanilla damage math and the shared cooldown ticker and holds the best item that can really hit this tick; returns "no swing" when none can.
- Breach swap: planner models the kit mace's Breach IV (assumed 15% armor effectiveness per level) so the mace is chosen when armor makes it worth it. Tested as a relation (breach mace > same mace without breach vs heavy armor).
- Stun slam: axe hit on a blocking target opens a 14 tick window; inside it a real smash (falling, fall distance > 1.5) may land on the recovering cooldown. Outside the window the 90% cooldown gate still applies. ASSUMPTION: the smash bonus is not scaled by the cooldown ticker.
- Lunge swap: `tickSpearMaceCombo` never existed (removed earlier). Spear is now part of the melee kit, so after a spear hit the planner swaps to whichever item's cooldown has recovered (tested: sword 13 ticks after a spear hit). The Lunge enchantment's own movement boost is not driven by RIFT; assumed spear reach 4.5 and spear damage are unverified.
- Pearl catch: exists (`tickPearlCatch`), NOT reviewed or tested this pass.
- Elytra mace + Wind Charge launch: exist (`tickAerial`, `tickWindChargeLaunch`, RiftAerial tested in plain Java), finite Wind Charges, NOT run in game.
- "Alien windcharge": I do not know what this refers to; nothing was built for it.

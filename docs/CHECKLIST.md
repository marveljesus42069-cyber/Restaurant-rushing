# Feature checklist
Legend: TESTED = unit tests pass in plain Java. WRITTEN = code exists, never compiled against Minecraft. NOT DONE.

| Feature | State |
|---|---|
| Tournament: equal trials, isolation, balanced finals, reproducible seeds, persistence | TESTED |
| Mode-specific genomes (sword/axe/mace/crystal+anchor/cart/spear/auto) | TESTED (generation); NOT wired into the combat goal, which still reads only the 8 base genes |
| Opponent profile with decay/confidence | TESTED (module); NOT wired into the fight goal |
| Explosion/armor/mace math | TESTED (formula sanity and tiers; not checked against live game numbers) |
| Survival arbiter, AUTO specialist scoring, hysteresis, combo planner | TESTED (module); NOT wired into the bot |
| AUTO candidate isolation in lab | WRITTEN |
| Terrain layouts in lab | WRITTEN |
| Anchor charge via vanilla routine | WRITTEN, API unverified |
| Flame arrow via vanilla mob-arrow path | WRITTEN, API unverified |
| Mace fake Slowness removal | WRITTEN |
| Real bow draw/release, real Flint and Steel use, real crossbow loading | NOT DONE |
| Real spear jab/charge/Lunge handling, hunger checks | NOT DONE |
| Wind Charge / Elytra mace sequencing, stun-slam confirmation | NOT DONE (existing code unreviewed) |
| Crystal item placement, D-tap/faceplace specialist techniques | NOT DONE |
| Central brain replacing the existing goal, movement overhaul | NOT DONE |
| Installable JAR / Gradle build | NOT DONE (no build files, per your note) |

## In-game tests needed once built
1. /rift lab auto with -Drift.candidates=4 -Drift.trials=2; confirm every candidate shows exactly 2 trials and no extra.
2. AUTO lab candidate: confirm activeGenome equals the candidate (no champion blend).
3. Anchor: confirm 4 anchors reach charge 4 and explode once each; watch for compile errors on RespawnAnchorBlock.charge.
4. Insta Cart: confirm the arrow burns and ignites the cart; check ProjectileUtil.getMobArrow compiles.

## Pass 2 additions
| Feature | State |
|---|---|
| Latency statistics and speed-bonus rule | TESTED (module). No in-game timing is collected yet; /rift latency NOT DONE |
| Sub-tick engine (threading, queue, stale cancel, shutdown) | TESTED (module). NOT wired to the bot; no snapshot builder exists |
| Auto-totem decision logic and sequence simulation | TESTED (module). Existing in-bot totem code (manageEmergencyTotem) was not replaced, so the new rules are NOT active; real pop event and inventory move NOT DONE |
| Quadruple anchor planner/state machine | TESTED (module). NOT wired: the bot still runs its old tickDoubleAnchor; real placement and real Glowstone item use NOT DONE |
| Fairness gates | TESTED (module). Nothing routes bot attacks through them yet; attribute check needs an in-game test |
| Latency-based tournament scoring | speedBonus TESTED; NOT added to RiftTournament scoring |

Quadruple anchor notes: a Respawn Anchor with charge 1 already explodes outside the Nether, so four anchors need four Glowstone, not sixteen (the old code charged each to 4). Explosions inside ~10 ticks of each other do not stack because of damage immunity, so the plan spaces detonations.

## Pass 3
| Feature | State |
|---|---|
| Finite totem supply in the bot (no conjured totems) | WRITTEN, not compiled; needs in-game check that pops drain the reserve and RIFT then stays without a totem |
| RiftTotemController wired in | NOT DONE (the bot's own offhand logic is kept, now bounded by the reserve) |
| RiftQuadAnchor wired in | NOT DONE |

## Pass 4
| Feature | State |
|---|---|
| Quad anchor wired into the bot via RiftQuadAnchor | WRITTEN, not compiled. State machine itself TESTED |
| Placement via real BlockItem use | NOT DONE (still setBlockAndUpdate; a mob has no player item-use path) |
| Glowstone charge via vanilla routine, finite supply, verified from block state | WRITTEN |
| In-game checks | 4 anchors reach charge >= 1 using 4 Glowstone; blasts are 10+ ticks apart; abort cleans up anchors; reserve persists |

## Pass 8
| Feature | State |
|---|---|
| Insta Cart real draw + release + hit confirmation | WRITTEN, not compiled; bow power curve TESTED |
| Xbow Cart (Flint and Steel use, real crossbow loading) | NOT DONE |

## Pass 9
| Feature | State |
|---|---|
| Crit rule (falling, not sprinting, charged) and jump-reset timing, RiftCrit | TESTED (module). Wired: tickCrit + x1.5 on the real attack value in doHurtTarget. WRITTEN, not compiled. Real jump-reset benefit UNMEASURED |
| Real item-use timing, RiftItemUse (crossbow charge = 25 - 5/Quick Charge level) | TESTED (module) |
| Xbow Cart state machine, RiftXbowCart (load, flint, rail+cart, crossbow, fire, confirm) | TESTED (module, happy path + 6 failure paths). Wired as cartStage 20. WRITTEN, not compiled |
| Real crossbow loading (startUsingItem, releaseUsingItem, charge read from CHARGED_PROJECTILES) | WRITTEN, API unverified on a mob |
| Real Flint and Steel use (UseOnContext with no player) | WRITTEN. A failure falls back to placing fire and is COUNTED (flintRealUses / flintFallbackUses) |
| Cobweb use, RiftCobweb (finite supply -Drift.cobwebs default 8, confirmed from block state, never webs RIFT) | TESTED (module). Placement via DirectionalPlaceContext + BlockItem.place. WRITTEN, not compiled |
| Old fake Xbow Cart (setBlock fire, charged projectile written by hand) | REMOVED |

## In-game tests needed for pass 9
1. Xbow Cart: log line "Xbow Cart finished" shows hits/misses/aborts and flint real vs fallback counts. If fallback > 0, FlintAndSteelItem.useOn does not accept a null player.
2. Crossbow: confirm the bot visibly draws for ~25 ticks and fires only after the charge component is set.
3. Cobweb: confirm the supply drops by exactly one per web block that appears, and RIFT never stands in its own web.
4. Crits: compare critHits/meleeHits with and without tickCrit in /rift lab; check Attributes.ATTACK_DAMAGE base is restored after each hit.
5. Unverified API names: UseOnContext(Level, Player, InteractionHand, ItemStack, BlockHitResult), DirectionalPlaceContext, LivingEntity.releaseUsingItem, getTicksUsingItem, hasEffect(MobEffects.BLINDNESS), fallDistance as a field.

## Legion fight
RIFT vs Legion in the world is NOT DONE: the Legion soldier entity, model and AI do not exist yet. Only the pure challenge runner exists (obsidian-legion-core).

## Pass 22 (sections 22-26)
| Feature | State |
|---|---|
| 22 Reaction chain tracker (observable, detected, selected, begun, executed, confirmed; ms and ticks; failures never recorded), RiftReactionTracker | TESTED (module). Used for totem chains in RiftSurvival. Other threat kinds (crystal, mace, pearl...) are NOT yet stamped by the bot |
| 22 Combo scheduler (wait kinds, predicted cooldown end, prepare, first valid tick, live recompute, cancel, idle accounting), RiftComboScheduler | TESTED (module). Wired only for survival pre-emption and diagnostics. The existing combo state machines (crystal, cart, anchor...) are NOT migrated onto it |
| 22 Latency tournament score, RiftLatencyScore -> RiftTournament.Result.speedBonus (clamped, failures penalised) | TESTED. Lab feeds it from the totem measure only; the other six measures have no recorder in the bot yet |
| 22 /rift latency: TPS, stage latencies, totem stats, ledger, scheduler queue and deferrals, worker metrics, score | WRITTEN, not compiled |
| 23 Sub-tick engine: snapshot decider (RiftSubTickBrain), tick-fraction extrapolation, no recompute of unchanged state, CPU %, server-thread exec delay, restart after close | TESTED (module, live thread). Wired in RiftSurvival; closed in RiftCombatBot.remove. WRITTEN, not compiled |
| 23 The worker requests totems and weapon preparation only. It never queues attacks. Weapon-prep request is counted, not acted on | by design / NOT DONE |
| 26 Threat ledger (vanilla immunity, crystals, anchors, TNT minecart, mace, arrows, fall; unobservable hazards rejected), RiftThreatLedger | TESTED (module). Scan code in RiftSurvival WRITTEN, not compiled |
| 26 Totem controller: predictive restore before a lethal hit, occupied offhand, release shield use, retry limit, oscillation count, sequence verdict, deaths from delayed handling | TESTED (10 required scenarios + extras). Executed through the existing equipTotemFromReserve |
| 26 Totem supply is the bot's finite reserve counter, not a real inventory | UNCHANGED, see AUDIT |
| 25 Quad anchor: target prediction between stages, early finish when target is down, mid-sequence totem wait, judgeSequence gate, RiftExplosiveChooser (1-4 anchors, crystal, melee, mace, pearl) | TESTED (module + 700 seeded simulated sequences, 0 RIFT deaths). The chooser is NOT yet called by AUTO |
| 24 FairnessTest incl. automatic source audit of entity/ and ai/ | TESTED. Audit is text matching, not a compiler check |
| 24 Pearl catch (deleted and kept enemy pearls) | NOT VANILLA: OFF by default (-Drift.unvanillaPearlCatch=true to restore) |
| 24 Threat, projectile and pearl scans now require line of sight | WRITTEN, not compiled |

## In-game tests needed for pass 22
1. Build first. New file RiftSurvival.java uses: EntityType.TNT_MINECART, Entity.fallDistance (field), LivingEntity.hasLineOfSight(Entity), BlockPos.betweenClosed, Entity.remove(RemovalReason), RespawnAnchorBlock.CHARGE.
2. /rift latency after a fight: totem chain stages and "restored BEFORE a predicted lethal hit" should be non-zero against crystals.
3. Worker CPU % and missed deadlines on your server at -Drift.subtickMicros=2000; raise it or set -Drift.subtick=false if TPS drops.
4. Kill the bot and stop the server: no leftover "rift-subtick" thread.

## Pass 22b (follow-up)
| Feature | State |
|---|---|
| AUTO quad start now uses RiftExplosiveChooser over 1-4 anchors and fires only the chosen count (RiftQuadAnchor.maxBlasts). Crystal/mace/melee offers are NOT in this comparison (separate controllers) and all four anchors are still placed, so a partial pick wastes the unfired ones | TESTED (module), bot wiring WRITTEN, not compiled |
| Latency measures now recorded: RESPOND_CRYSTAL, MACE_COUNTER, ESCAPE_EXPLOSION (hazard seen -> resolved, failure if health dropped), SHIELD_PUNISH (block seen -> shield really down), COMBO_STAGE (quad blasts) | WRITTEN, not compiled. These are approximations, not exact reaction timings |
| PUNISH_EXPOSED now recorded (shield lowered -> next real hit within 20 ticks, else failure). Combo scheduler still not driving the existing combos | NOT DONE |

## Pass 23 (master prompt: Legion overhaul + RIFT voice)
| Feature | State |
|---|---|
| LegionTactics (pure): 8 duties, bearings spread by golden angle, wider ring vs explosives, retreat <35% / resume >70%, flank behind enemy, tank on facing side, rush to interrupt explosive in hand or failed mace dive, focus-fire cap 60% | TESTED (TacticsTest, 19 checks), NOT run in game |
| LegionTacticsGoal wired into LegionSoldier (positioning only; vanilla MeleeAttackGoal still does all attacking) | WRITTEN, compile via CI pending |
| Archer / Crystal / Anchor duties only position at range; soldiers still carry swords (no bows, crystals, anchors yet) | NOT DONE |
| Support duty does not yet walk to injured allies; commander target assignment is tested but the entity side still targets RIFT only | NOT DONE |
| RiftVoice (chat lines): REMOVED at user request. RIFT no longer talks in chat |
| Still missing vs prompt: dedicated W-tap/sprint-reset module, jitter fixes, Elytra audit, Thorns check in kit | NOT DONE / not verified |

## Pass 23b
| Feature | State |
|---|---|
| RiftCrowd: against several Monster foes RIFT finishes the weakest close attacker first, sticky to avoid flip-flop; only while no quad sequence is running and only when his target is already a Monster (players are never swapped away) | TESTED (CrowdTest), bot wiring WRITTEN, compile via CI pending, NOT run in game |
| Not addressed yet: escaping a surround (moving to the open side), swarm totem budget | NOT DONE |

## Pass 23c
| Feature | State |
|---|---|
| ROOT CAUSE candidate for weak play vs real players: all enemy prediction read getDeltaMovement(), which is zero/stale for real players on the server. Now RiftMotion measures velocity from positions each tick (teleport-safe, smoothed, bounded). 18 reads in RiftCombatBot/RiftSurvival switched to motionOf() | TESTED (MotionTest), wiring WRITTEN, NOT confirmed in game |
| Renderers now call vanilla HumanoidMobRenderer.extractHumanoidRenderState (attack swing, item use, elytra, crouch poses) | Compiles, NOT confirmed in game |
| Cart PvP: not changed yet. Known limits: one rail under a single predicted point, enemy must stay within 5.5 blocks of it, bow-draw prediction uses a genome constant, TNT fuse timing unverified | NOT DONE |

## Pass 23d
| Feature | State |
|---|---|
| AUTO brain gates now ON by default: AUTO runs one specialist chosen by RiftBrain (situation + counters to observed style + measured results, with hold/hysteresis) instead of every controller at once. Sequences already in progress (quad, cart, crystal, mace/aerial) still finish. Revert with -Drift.brain=false | WRITTEN, brain logic unit-tested, NOT validated in game |
| Found: RiftSwordPlay (W-tap, S-tap, sprint reset, block-hit) exists and is tested but the bot never calls it. Mobs may not get the player sprint-knockback bonus, so wiring it blind could change nothing or hurt | NOT WIRED, needs in-game check |

## Pass 23e
| Feature | State |
|---|---|
| RiftTrace flight recorder: logs every change of mode / wind-launch phase / aerial / cart / quad / crystal / heal / elytra with distance and HP, and LOOK-AWAY when his head is >60 degrees off the enemy for 20+ ticks. Last 40 lines are printed at the end of /rift latency | TESTED (TraceTest), wiring WRITTEN, compile via CI |
| Wind-charge launch cooldown 80 -> 160 ticks (reported: charged about 3 times without focus) | WRITTEN, NOT validated |
| Reported, not yet diagnosed: looks in one direction, moves weirdly. Needs the trace from a real fight | OPEN |
| Mace attribute swap / breach swap as a mace-cooldown technique: not implemented. It would act on attack cooldown, which RiftFairness currently forbids bypassing; needs a decision before any work | OPEN |

## Pass 23f
| Feature | State |
|---|---|
| Attribute swap, breach swap, stun slam: ALREADY existed (RiftSwapPlanner, shared cooldown ticker, picks the item whose cooldown is ready) | TESTED earlier, not validated in game |
| NEW: a falling mace smash (fall > 1.5, smash bonus > 0) may swing before the mace cooldown recovers; the base damage is still scaled by cooldown, only the unscaled smash bonus is free. On the ground the cooldown still applies. Revert with -Drift.smashAnyCooldown=false | TESTED (SmashTest), ASSUMES the bonus is unscaled in 26.2 (unmeasured) |

## Pass 23g
| Feature | State |
|---|---|
| RiftWebBreak: stuck in a cobweb he mines it with the sword in the vanilla time (8 ticks grounded, x5 slower airborne), looks at it, skips a tick to hit when the enemy is in reach and a hit is ready | TESTED (WebBreakTest), bot wiring WRITTEN, NOT confirmed in game |
| Insta cart: rail spot is now re-aimed at the moment of release from the enemy's measured velocity and the arrow's flight time; draw no longer aborts when the enemy drifts up to 10 blocks; he watches the enemy while drawing | WRITTEN, NOT confirmed in game |
| Xbow cart "forgot the flint and steel": cause NOT found from code. The recorder now logs where it aborted (phase, ticks, flint in hand, crossbow charged, fire lit) | OPEN, needs the trace |
| Crystals: combo only starts at 2-5 blocks and when the real damage/safety check passes. Recorder logs when he is in range but no base qualifies | OPEN, needs the trace |
| /rift latency: green click-to-copy button for the whole report, also saved to rift-report.txt | WRITTEN, ClickEvent.CopyToClipboard API unverified until CI |

## Pass 23h (from the first real trace, a bot-vs-bot sword lab)
| Finding | State |
|---|---|
| LOOK-AWAY confirmed in sword melee range (head 111 degrees off the enemy at 3 blocks for 28 ticks). Likely cause: vanilla limits the mob head to 75 degrees from the body and the body turns toward its walking direction. getMaxHeadYRot() widened to 150 | WRITTEN, to be confirmed by the next trace (it now logs body yaw too) |
| Trace lines now carry the bot id (#id) because two lab bots write into one trace | DONE |
| Insta cart aborted mid-draw at 19.6 blocks: reason unknown; the abort now says which condition fired | DONE (diagnostic) |
| 13 of 50 weapon switches were back-and-forth; worker missed 2.4 percent of its 2 ms deadlines; both left as-is | NOTED |

## Pass 23i
| Feature | State |
|---|---|
| Commander: plain UNENCHANTED mace; wind charge at his feet for height (6 charges), then dives onto the target (LegionMace). Smash damage comes from the vanilla mace; ASSUMES mobs get the mace fall-distance bonus in Mob.doHurtTarget on 26.2 (unverified). Melee interval 34 ticks so he cannot out-swing a player's mace cooldown | TESTED (MaceTest), entity wiring WRITTEN, NOT confirmed in game |
| Legion coordination: assassins hold a flank point until two allies are on RIFT or they are behind him; vanguards/tanks open; rushes are never held back | TESTED (TacticsTest), wiring WRITTEN |
| RIFT: weapon-switch thrash guard (no A->B->A bounce inside 4 ticks unless survival) after 13 of 50 switches were back-and-forth | TESTED (existing governor tests still pass), NOT validated in game |

## Pass 23j (code audit)
| Finding | Fix |
|---|---|
| Threat detector ran a line-of-sight raycast for every nearby living entity every tick (hundreds in a Legion fight) before checking for a mace | Mace test first, raycast only for actual mace holders; velocity of mace holders observed every tick |
| Wind-cancel verification still read a player's unreliable getDeltaMovement() | Uses measured motionOf() |
| Audited and found fine: direct getTarget() dereference (guarded), server null handling, RiftSurvival scans (item filter before LOS) | none needed |

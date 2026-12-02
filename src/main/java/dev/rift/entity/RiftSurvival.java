package dev.rift.entity;

import dev.rift.ai.*;
import dev.rift.ai.RiftReactionTracker.Kind;
import dev.rift.ai.RiftReactionTracker.Stage;
import dev.rift.ai.RiftThreatLedger.Mitigation;
import dev.rift.ai.RiftTotemController.Op;
import dev.rift.ai.RiftTotemController.Order;
import dev.rift.ai.RiftTotemController.View;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-thread side of RIFT's survival and latency systems (sections 22, 23, 26). It
 *  - scans only what RIFT can SEE (line of sight, vision range) into the threat ledger, with RIFT's own real armor,
 *  - lets the pure RiftTotemController decide every offhand operation, and executes it on the server thread,
 *  - publishes an immutable snapshot to the sub-tick worker and executes its validated requests at the start of the tick,
 *  - records reaction chains, replacement latency and the latency score.
 * The worker thread never sees this class or the world. NOTE: written against the Minecraft API but not compiled in the build environment.
 */
public final class RiftSurvival {
    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("rift.subtick"));
    private static final long INTERVAL_MICROS = Long.getLong("rift.subtickMicros", 2000L);
    private static final Set<RiftSurvival> LIVE = ConcurrentHashMap.newKeySet();

    private final RiftCombatBot bot;
    public final RiftThreatLedger ledger = new RiftThreatLedger();
    public final RiftTotemController totem = new RiftTotemController();
    public final RiftReactionTracker tracker = new RiftReactionTracker(RiftDiagnostics.LATENCY);
    public final RiftLatencyScore score = new RiftLatencyScore();
    public final RiftComboScheduler combo = new RiftComboScheduler();
    private RiftSubTickEngine engine;
    private long epoch = 1, lastTargetId = 0, hazardSeenNanos = 0;
    private boolean popThisTick;
    private long blockSeenTick = -1, lastStageTick = -1, exposedSince = -1;
    private final java.util.Map<String, double[]> seen = new java.util.HashMap<>();   // hazard key -> {firstTick, hpAtFirst, kindOrdinal}
    public int engineTotemRuns, enginePrepareRequests, preemptiveRestores;

    RiftSurvival(RiftCombatBot bot) { this.bot = bot; LIVE.add(this); }

    // ------------------------------------------------------------------------------------------------ per tick
    void tick() {
        if (bot.level().isClientSide() || !bot.survivalActive()) return;
        long now = bot.level().getGameTime(); long t0 = System.nanoTime();
        var m = new Mitigation(bot.level().getDifficulty().getId(), bot.getArmorValue(),
                bot.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS), 16, 0);
        // 1. execute what the worker validated last tick (server thread only; every hook re-checks the live state)
        var target = bot.getTarget(); long targetId = target == null ? 0 : target.getId() + 1L;
        if (targetId != lastTargetId) { epoch++; lastTargetId = targetId; combo.cancelAll("target changed"); }
        if (engine != null) engine.drain(now, epoch, targetId, 4);
        // 2. perceive (legitimately), 3. decide with the pure controller, 4. execute
        scan(now, m);
        double hp = bot.getHealth(), abs = bot.getAbsorptionAmount();
        long lethal = ledger.firstLethalTick(hp, abs, now, 40);
        if (lethal != Long.MAX_VALUE && hazardSeenNanos == 0) hazardSeenNanos = t0; else if (lethal == Long.MAX_VALUE) hazardSeenNanos = 0;
        boolean haveTotem = bot.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
        boolean offUse = bot.isUsingItem() && bot.getUsedItemHand() == InteractionHand.OFF_HAND;
        var v = new View(now, hp, abs, haveTotem, bot.survivalReserve() > 0 ? 0 : -1, ledger.predictedTotal(now, 12), false,
                popThisTick, offUse, !haveTotem && !bot.getOffhandItem().isEmpty(), lethal != Long.MAX_VALUE);
        Order o = totem.evaluate(v);
        if (o.op() == Op.SWAP_TOTEM_TO_OFFHAND) {
            String id = "totem@" + now;
            tracker.mark(id, Kind.TOTEM, Stage.OBSERVABLE, hazardSeenNanos != 0 ? hazardSeenNanos : t0, now);
            tracker.mark(id, Kind.TOTEM, Stage.DETECTED, t0, now); tracker.mark(id, Kind.TOTEM, Stage.SELECTED, System.nanoTime(), now);
            if (o.interruptsOffense()) combo.cancelAll("survival preempt");     // combo / charge / placement steps drop for this tick
            tracker.mark(id, Kind.TOTEM, Stage.BEGUN, System.nanoTime(), now);
            bot.survivalRestoreTotem();
            tracker.mark(id, Kind.TOTEM, Stage.EXECUTED, System.nanoTime(), now);
            boolean ok = bot.getOffhandItem().is(Items.TOTEM_OF_UNDYING);     // never assume: read the real offhand
            totem.confirm(now, ok);
            if (ok) { tracker.mark(id, Kind.TOTEM, Stage.CONFIRMED, System.nanoTime(), now); tracker.complete(id); if (lethal != Long.MAX_VALUE) preemptiveRestores++;
                score.record(RiftLatencyScore.Measure.REPLACE_TOTEM, true, false, 0, 0); }
            else { tracker.abandon(id); score.record(RiftLatencyScore.Measure.REPLACE_TOTEM, false, false, 1, 0); }
        }
        trackResolved(now, hp + abs);
        trackBlocking(now, target);
        popThisTick = false;
        // 5. publish the next immutable snapshot for the worker
        if (ENABLED) publish(now, hp, abs, bot.getOffhandItem().is(Items.TOTEM_OF_UNDYING), lethal, targetId, target);
    }

    /** A hazard RIFT saw that is gone again without costing health counts as a successful response; one that cost health is a failure. */
    private void trackResolved(long now, double life) {
        for (var h : ledger.within(now, 40)) seen.putIfAbsent(h.key(), new double[]{now, life, h.kind().ordinal()});
        var it = seen.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next(); double[] v = e.getValue();
            boolean live = false; for (var h : ledger.within(now, 40)) if (h.key().equals(e.getKey())) { live = true; break; }
            if (live && now - v[0] < 60) continue;
            it.remove(); if (live) continue;
            var k = RiftThreatLedger.Kind.values()[(int) v[2]]; int ticks = (int) (now - v[0]); boolean ok = life >= v[1] - 2.0;
            RiftLatencyScore.Measure m = switch (k) { case CRYSTAL -> RiftLatencyScore.Measure.RESPOND_CRYSTAL; case MACE -> RiftLatencyScore.Measure.MACE_COUNTER;
                case ANCHOR, TNT_CART, TNT -> RiftLatencyScore.Measure.ESCAPE_EXPLOSION; default -> null; };
            if (m != null && ticks <= 40) score.record(m, ok, false, ticks, 0);
        }
    }
    private void trackBlocking(long now, LivingEntity t) {
        boolean b = t != null && t.isBlocking();
        if (b) { if (blockSeenTick < 0) blockSeenTick = now; exposedSince = -1; }
        else { if (blockSeenTick >= 0 && t != null) exposedSince = now; blockSeenTick = -1; }   // shield just lowered: opening starts
        if (exposedSince >= 0 && now - exposedSince > 20) { score.record(RiftLatencyScore.Measure.PUNISH_EXPOSED, false, false, 20, 0); exposedSince = -1; }
    }
    /** Axe hit on a blocking victim: success only if the shield really went down; ticks = from first seeing the block. */
    void noteShieldPunish(boolean shieldDown, long now) {
        score.record(RiftLatencyScore.Measure.SHIELD_PUNISH, shieldDown, false, blockSeenTick < 0 ? 40 : (int) (now - blockSeenTick), 0);
    }
    /** A real melee hit landed: closes an open 'exposed opponent' window (opened when the victim lowered a shield). */
    void noteHit(long now) {
        if (exposedSince >= 0) { score.record(RiftLatencyScore.Measure.PUNISH_EXPOSED, true, false, (int) (now - exposedSince), 0); exposedSince = -1; }
    }
    /** A combo stage completed; ticks since the previous stage of the same fight (gaps over 100 ticks start a new combo). */
    void noteStage(long now) {
        if (lastStageTick >= 0 && now - lastStageTick <= 100) score.record(RiftLatencyScore.Measure.COMBO_STAGE, true, false, (int) (now - lastStageTick), 0);
        lastStageTick = now;
    }

    private void publish(long now, double hp, double abs, boolean haveTotem, long lethal, long targetId, LivingEntity target) {
        if (engine == null) {
            engine = new RiftSubTickEngine(32, INTERVAL_MICROS, new RiftSubTickBrain(new RiftSubTickBrain.Hooks() {
                @Override public void restoreTotem() { engineTotemRuns++; if (!bot.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) bot.survivalRestoreTotem(); }
                @Override public void prepareWeapon() { enginePrepareRequests++; }   // weapon choice itself stays in the gated attack path
            }));
        }
        if (!engine.isRunning()) engine.start();
        int ready = bot.survivalTicksToAttackReady();
        double dist = target == null ? 99.0 : bot.distanceTo(target);
        engine.publish(new RiftSubTickEngine.Snapshot(now, epoch, System.nanoTime(), hp, abs, haveTotem, bot.survivalReserve(),
                ledger.predictedTotal(now, 12), dist, ready <= 0, targetId, false, lethal, ready));
    }

    // ------------------------------------------------------------------------------------------------ perception
    private boolean visible(net.minecraft.world.entity.Entity e) { return bot.distanceTo(e) <= RiftFairness.VISION_RANGE && bot.hasLineOfSight(e); }

    private void scan(long now, Mitigation m) {
        ledger.expire(now); var lvl = bot.level();
        for (EndCrystal c : lvl.getEntitiesOfClass(EndCrystal.class, bot.getBoundingBox().inflate(10.0), x -> x.isAlive() && !bot.survivalIsOwnCrystal(x))) {
            Vec3 p = c.position(); double d = p.distanceTo(bot.position());
            ledger.put(RiftThreatLedger.explosion("c" + c.getId(), RiftThreatLedger.Kind.CRYSTAL, RiftCombatMath.CRYSTAL_POWER, d, bot.survivalExposure(p), now + 2, m, visible(c)));
        }
        for (var e : lvl.getEntitiesOfClass(net.minecraft.world.entity.Entity.class, bot.getBoundingBox().inflate(12.0), x -> x.isAlive() && x.getType() == net.minecraft.world.entity.EntityTypes.TNT_MINECART && !bot.survivalIsOwnCart(x))) {
            Vec3 p = e.position();
            ledger.put(RiftThreatLedger.explosion("t" + e.getId(), RiftThreatLedger.Kind.TNT_CART, 4.0, p.distanceTo(bot.position()), bot.survivalExposure(p), now + 2, m, visible(e)));
        }
        for (LivingEntity e : lvl.getEntitiesOfClass(LivingEntity.class, bot.getBoundingBox().inflate(9.0, 16.0, 9.0), x -> x != bot && x.isAlive() && x.getMainHandItem().is(Items.MACE))) {
            double above = e.getY() - bot.getY(); boolean falling = !e.onGround() && e.getDeltaMovement().y < -0.3;
            if (above <= 2.0 && !falling) continue;
            double vy = Math.max(0.4, -e.getDeltaMovement().y); long eta = now + (long) Math.ceil(Math.max(0.0, above) / vy);
            ledger.put(RiftThreatLedger.mace("m" + e.getId(), Math.max(0.0, e.fallDistance) + Math.max(0.0, above), 0, eta, m, visible(e)));
        }
        for (Projectile pr : lvl.getEntitiesOfClass(Projectile.class, bot.getBoundingBox().inflate(16.0), x -> x.isAlive() && x.getOwner() != bot && x instanceof AbstractArrow)) {
            Vec3 rel = pr.position().subtract(bot.position().add(0, 0.9, 0)), vel = pr.getDeltaMovement(); double sp2 = vel.lengthSqr(); if (sp2 < 0.04) continue;
            double t = Math.max(0.0, Math.min(20.0, -rel.dot(vel) / sp2)); if (rel.add(vel.scale(t)).lengthSqr() > 1.44) continue;
            ledger.put(RiftThreatLedger.projectile("p" + pr.getId(), Math.ceil(Math.sqrt(sp2) * 2.0), now + (long) Math.ceil(t), m, visible(pr)));
        }
        if (!bot.onGround() && bot.fallDistance > 8.0 && !bot.isFallFlying())
            ledger.put(RiftThreatLedger.fall("fall", bot.fallDistance + 2.0, now + 5));
        if (now % 5 == 0) scanAnchors(now, m);
    }

    /** Charged respawn anchors RIFT can see (outside the Nether they explode). RIFT's own planned anchors are excluded. */
    private void scanAnchors(long now, Mitigation m) {
        var lvl = bot.level(); BlockPos c = bot.blockPosition(); Vec3 eye = bot.getEyePosition();
        for (BlockPos pos : BlockPos.betweenClosed(c.offset(-6, -3, -6), c.offset(6, 3, 6))) {
            var st = lvl.getBlockState(pos);
            if (!st.is(Blocks.RESPAWN_ANCHOR) || st.getValue(RespawnAnchorBlock.CHARGE) <= 0 || bot.survivalIsOwnAnchor(pos)) continue;
            Vec3 ctr = Vec3.atCenterOf(pos);
            var hit = lvl.clip(new ClipContext(eye, ctr, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, bot));
            boolean seen = hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos);
            ledger.put(RiftThreatLedger.explosion("a" + pos.asLong(), RiftThreatLedger.Kind.ANCHOR, 5.0, ctr.distanceTo(bot.position()), bot.survivalExposure(ctr), now + 7, m, seen));
        }
    }

    // ------------------------------------------------------------------------------------------------ events from the bot
    /** A real totem pop was observed (offhand totem gone after damage, still alive). Called by hurtServer after the same-tick replacement. */
    void onPop(long nowTick, long popStartNanos, boolean replaced, boolean hadSpare) {
        popThisTick = true; epoch++;
        totem.evaluate(new View(nowTick, bot.getHealth(), bot.getAbsorptionAmount(), false, hadSpare ? 0 : -1, 0, false, true));
        if (replaced) {
            totem.confirm(nowTick, true);
            String id = "pop@" + nowTick;
            tracker.mark(id, Kind.TOTEM, Stage.OBSERVABLE, popStartNanos, nowTick); tracker.mark(id, Kind.TOTEM, Stage.CONFIRMED, System.nanoTime(), nowTick); tracker.complete(id);
            score.record(RiftLatencyScore.Measure.REPLACE_TOTEM, true, false, 0, 0);
        } else score.record(RiftLatencyScore.Measure.REPLACE_TOTEM, false, false, 1, 0);
    }

    void onDeath(boolean offhandWasTotem, boolean spareAvailable) { totem.onDeath(offhandWasTotem, spareAvailable); score.record(RiftLatencyScore.Measure.REPLACE_TOTEM, false, true, 0, 0); }

    /** Entity unloaded / removed / server stopping: stop the worker thread and forget this bot. */
    public void close() { if (engine != null) engine.close(); engine = null; LIVE.remove(this); combo.cancelAll("entity removed"); }

    // ------------------------------------------------------------------------------------------------ diagnostics
    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append("\nAuto-totem: ").append(totem.report());
        sb.append("\nThreat ledger: ").append(ledger.size()).append(" live hazards, ").append(ledger.rejectedHidden).append(" rejected (not observable), ")
          .append(preemptiveRestores).append(" totems restored BEFORE a predicted lethal hit");
        sb.append("\nReaction chains: ").append(tracker.completed).append(" confirmed, ").append(tracker.failed).append(" failed/abandoned, ").append(tracker.openCount()).append(" open");
        sb.append("\nCombo scheduler: ").append(combo.report());
        sb.append("\nSub-tick worker: ").append(engine == null ? "not started" : engine.metrics() + ", queued " + engine.queued()
                + ", totem requests run " + engineTotemRuns + ", weapon-prep requests " + enginePrepareRequests);
        sb.append("\nLatency score: ").append(score.report());
        return sb.toString();
    }

    public double scoreTotal() { return score.total(); }

    public static String reportAll() {
        if (LIVE.isEmpty()) return "\n(no RIFT in the world: no survival diagnostics)";
        StringBuilder sb = new StringBuilder(); int i = 1;
        for (RiftSurvival s : LIVE) sb.append("\n-- RIFT #").append(i++).append(s.report());
        return sb.toString();
    }
}

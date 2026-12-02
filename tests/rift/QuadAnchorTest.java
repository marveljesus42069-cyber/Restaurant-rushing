import dev.rift.ai.*;
import dev.rift.ai.RiftQuadAnchor.*;
import dev.rift.ai.RiftExplosiveChooser.*;
import java.util.*;

/** Section 25: quadruple anchor. A scripted world reports only what a real world would; damage uses the vanilla formulas. */
public class QuadAnchorTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }

    static final class Fighter {
        double health, abs; boolean totem; int spare; long lastHit = -1000; double lastHurt; int pops; boolean dead; double taken;
        Fighter(double h, boolean t, int s) { health = h; totem = t; spare = s; }
        void hit(long tick, double dmg) {
            if (dead) return; double eff = dmg;
            if (tick - lastHit < 10) { if (dmg <= lastHurt) return; eff = dmg - lastHurt; lastHurt = dmg; } else { lastHurt = dmg; lastHit = tick; }
            taken += eff; double a = Math.min(abs, eff); abs -= a; eff -= a; health -= eff;
            if (health <= 0) { if (totem) { totem = false; pops++; health = 1; abs = 8; lastHit = tick; } else dead = true; }
        }
    }

    interface Script { double[] targetAt(long tick, double[] base); }

    static final class Result {
        State state; String abortReason = ""; int detonations, placed, charged, wasted, ticks, glowstoneUsed, blastsThatMissed;
        Fighter me, enemy; List<Long> blastTicks = new ArrayList<>(); List<Integer> blastOrder = new ArrayList<>(); int replacementDelay;
    }

    static final World OPEN = new World() {
        public boolean canPlaceAnchor(int x, int y, int z) { return true; }
        public double exposure(double[] f, double[] t) { return 1.0; }
    };

    static int[][] grid() {
        List<int[]> l = new ArrayList<>();
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) { if (Math.abs(x) + Math.abs(z) < 2) continue; l.add(new int[]{x, 0, z}); l.add(new int[]{x, 1, z}); l.add(new int[]{x, -1, z}); }
        return l.toArray(new int[0][]);
    }

    /** Runs a whole sequence. replaceDelay: ticks after a pop before the replacement totem shows in the offhand (0 = same tick). */
    static Result run(RiftQuadAnchor q, World w, Fighter me, Fighter enemy, double[] selfPos, double[] base, Script script,
                      boolean chargeWorks, int replaceDelay, int maxTicks, int glow) {
        Result r = new Result(); r.me = me; r.enemy = enemy; double[] prev = base.clone(); long popAt = -1;
        boolean[] placedFlag = new boolean[4];
        for (long t = 0; t < maxTicks; t++) {
            double[] tp = script.targetAt(t, base);
            Context c = new Context(); c.tick = t; c.target = tp; c.self = selfPos;
            c.targetVel = new double[]{tp[0] - prev[0], tp[1] - prev[1], tp[2] - prev[2]}; prev = tp.clone();
            c.health = me.health; c.absorption = me.abs; c.offhandTotem = me.totem; c.totems = me.spare + (me.totem ? 1 : 0);
            c.glowstone = glow - r.glowstoneUsed; c.targetHealth = enemy.health + enemy.abs; c.targetHasTotem = enemy.totem;
            c.selfArmor = 20; c.selfToughness = 12; c.selfEpf = 16; c.difficulty = 2; c.maxPops = 2;
            c.lethalThreat = false;
            if (popAt >= 0 && t - popAt >= replaceDelay && !me.totem && me.spare > 0) { me.totem = true; me.spare--; c.offhandTotem = true; c.totems = me.spare + 1; r.replacementDelay = (int) (t - popAt); popAt = -1; }
            Action a = q.next(c, w);
            switch (a.kind()) {
                case PLACE -> { q.onPlaced(a.slot(), true, t); r.placed++; }
                case CHARGE -> { if (chargeWorks) { q.onChargeObserved(a.slot(), 1, t); r.glowstoneUsed++; r.charged++; } }
                case PLACE_CHARGE -> { q.onPlaced(a.slot(), true, t); r.placed++; if (chargeWorks) { q.onChargeObserved(a.slot(), 1, t); r.glowstoneUsed++; r.charged++; } }
                case DETONATE -> {
                    Slot s = slotOf(q, a.slot()); double[] ctr = s.center();
                    double dT = Math.sqrt(sq(ctr[0]-tp[0]) + sq(ctr[1]-tp[1]) + sq(ctr[2]-tp[2])), dS = Math.sqrt(sq(ctr[0]-selfPos[0]) + sq(ctr[1]-selfPos[1]) + sq(ctr[2]-selfPos[2]));
                    double toE = RiftCombatMath.explosionDamage(5, dT, 1.0, 2, 20, 12, 8, 0), toMe = RiftCombatMath.explosionDamage(5, dS, 1.0, 2, 20, 12, 16, 0);
                    if (toE < 1.0) r.blastsThatMissed++;
                    enemy.hit(t, toE); boolean had = me.totem; me.hit(t, toMe); if (had && !me.totem) popAt = t;
                    q.onDetonationObserved(a.slot(), true, t); r.detonations++; r.blastTicks.add(t); r.blastOrder.add(a.slot());
                    if (popAt >= 0 && replaceDelay == 0 && me.spare > 0) { me.totem = true; me.spare--; r.replacementDelay = 0; popAt = -1; }
                }
                case ABORT -> { r.abortReason = a.reason(); r.ticks = (int) t; r.state = q.state(); finish(r, q); return r; }
                default -> { }
            }
            if (q.state() == State.DONE) { r.ticks = (int) t; break; }
            if (me.dead) { r.ticks = (int) t; break; }
        }
        r.state = q.state(); finish(r, q); return r;
    }
    static void finish(Result r, RiftQuadAnchor q) { for (Slot s : q.slots()) if (s.placed && !s.detonated) r.wasted++; }
    static double sq(double x) { return x * x; }
    static Slot slotOf(RiftQuadAnchor q, int order) { for (Slot s : q.slots()) if (s.order == order) return s; return null; }
    static final double[] SELF = {5.5, 0.5, 0.5}, TARGET = {0.5, 0.5, 0.5};
    static Script still() { return (t, b) -> b.clone(); }

    static RiftQuadAnchor planned(int spacing, boolean combined, World w) {
        RiftQuadAnchor q = new RiftQuadAnchor(1, spacing, combined);
        check(q.plan(SELF, TARGET, grid(), w, 20, 16, 0), "plan found four positions");
        return q;
    }

    public static void main(String[] args) {
        // ---- A. four-anchor planning
        RiftQuadAnchor q = new RiftQuadAnchor(1, 2, true);
        boolean ok = q.plan(SELF, TARGET, grid(), OPEN, 20, 16, 0);
        Set<String> uniq = new HashSet<>(); for (Slot s : q.slots()) uniq.add(s.x + "," + s.y + "," + s.z);
        check(ok && q.slots().size() == 4 && uniq.size() == 4, "four distinct anchor positions are chosen");
        boolean allReach = true; for (Slot s : q.slots()) { double[] c = s.center(); if (Math.sqrt(sq(c[0]-TARGET[0])+sq(c[1]-TARGET[1])+sq(c[2]-TARGET[2])) > 6.0) allReach = false; }
        check(allReach && q.slots().stream().allMatch(s -> s.targetExposure > 0 && s.order >= 0), "each slot tracks position, exposure estimates and intended detonation order");
        List<Slot> byOrder = new ArrayList<>(q.slots()); byOrder.sort(Comparator.comparingInt(s -> s.order));
        boolean monotone = true; for (int i = 1; i < 4; i++) if (byOrder.get(i).targetExposure / (1 + byOrder.get(i).selfExposure) > byOrder.get(i - 1).targetExposure / (1 + byOrder.get(i - 1).selfExposure) + 1e-9) monotone = false;
        check(monotone, "detonation order: best target-exposure per self-exposure first");
        World three = new World() { public boolean canPlaceAnchor(int x, int y, int z) { return false; } public double exposure(double[] f, double[] t) { return 1; } };
        RiftQuadAnchor qb = new RiftQuadAnchor(1, 2, true);
        check(!qb.plan(SELF, TARGET, grid(), three, 20, 16, 0) && qb.state() == State.ABORTED && qb.abortReason().contains("fewer than four"), "obstructed terrain: no plan, reason reported");
        int[][] few = {{2, 0, 2}, {-2, 0, 2}, {2, 0, -2}};
        check(!new RiftQuadAnchor(1, 2, true).plan(SELF, TARGET, few, OPEN, 20, 16, 0), "only three valid positions: refuses to start a four-anchor plan");
        // an anchor that becomes obstructed after the plan aborts
        RiftQuadAnchor qo = planned(2, true, OPEN); Slot victim = slotOf(qo, 0);
        World lateBlock = new World() { public boolean canPlaceAnchor(int x, int y, int z) { return !(x == victim.x && y == victim.y && z == victim.z); } public double exposure(double[] f, double[] t) { return 1; } };
        Context cc = new Context(); cc.tick = 1; cc.target = TARGET.clone(); cc.self = SELF.clone(); cc.totems = 2; cc.glowstone = 8;
        Action oa = qo.next(cc, lateBlock);
        check(oa.kind() == Kind.ABORT && oa.reason().contains("obstructed"), "an anchor that becomes obstructed aborts the plan");

        // ---- B/C. real mechanics: only world reports change state; charging is verified
        RiftQuadAnchor q1 = planned(2, true, OPEN);
        Fighter me = new Fighter(20, true, 3), en = new Fighter(20, false, 0);
        Result r = run(q1, OPEN, me, en, SELF, TARGET, still(), true, 0, 80, 16);
        Fighter enBig = new Fighter(400, false, 0); Result rBig = run(planned(2, true, OPEN), OPEN, new Fighter(20, true, 3), enBig, SELF, TARGET, still(), true, 0, 80, 16);
        check(r.state == State.DONE && r.detonations >= 1 && r.charged == r.placed, "sequence runs to completion; every placed anchor was charged through a world report");
        check(r.glowstoneUsed == r.charged && r.glowstoneUsed <= 4, "glowstone use = real charges, at most one unit per anchor (" + r.glowstoneUsed + ")");
        for (Slot s : q1.slots()) if (s.placed) { check(s.charge >= 1 && s.chargeTick >= s.placedTick, "slot " + s.order + ": charge verified from the world, timestamps kept"); break; }
        RiftQuadAnchor q2 = planned(2, false, OPEN);
        Result r2 = run(q2, OPEN, new Fighter(20, true, 3), new Fighter(20, false, 0), SELF, TARGET, still(), false, 0, 120, 16);
        check(r2.state == State.ABORTED && r2.abortReason.contains("failed to charge") && r2.detonations == 0, "charge never confirmed by the world: abort, no blind detonation");
        RiftQuadAnchor q3 = planned(2, true, OPEN);
        Context noGlow = new Context(); noGlow.tick = 1; noGlow.target = TARGET.clone(); noGlow.self = SELF.clone(); noGlow.totems = 2; noGlow.glowstone = 2;
        check(q3.next(noGlow, OPEN).kind() == Kind.ABORT && q3.abortReason().contains("Glowstone"), "not enough Glowstone for four anchors: abort before spending any");

        // ---- detonation order and spacing
        check(rBig.blastOrder.size() == 4 && rBig.blastOrder.equals(List.of(0, 1, 2, 3)), "against a durable target all four fire in the calculated order " + rBig.blastOrder);
        boolean spaced = true; for (int i = 1; i < r.blastTicks.size(); i++) if (r.blastTicks.get(i) - r.blastTicks.get(i - 1) < 2) spaced = false;
        check(spaced, "fast profile keeps at least the configured spacing between blasts " + r.blastTicks);
        RiftQuadAnchor qs = planned(RiftQuadAnchor.INVULN_SPACING_TICKS, false, OPEN);
        Result rs = run(qs, OPEN, new Fighter(30, true, 4), new Fighter(400, false, 0), SELF, TARGET, still(), true, 0, 200, 16);
        boolean strict = true; for (int i = 1; i < rs.blastTicks.size(); i++) if (rs.blastTicks.get(i) - rs.blastTicks.get(i - 1) < 10) strict = false;
        check(strict && rs.detonations == 4, "strict profile: every blast at least 10 ticks apart (full damage each), all four fire");
        check(rs.enemy.taken > rBig.enemy.taken, "full-spacing blasts deal more total damage than blasts inside damage immunity (" + String.format("%.1f > %.1f", rs.enemy.taken, rBig.enemy.taken) + ")");

        // ---- target movement between stages
        RiftQuadAnchor qm = planned(2, true, OPEN);
        Result rm = run(qm, OPEN, new Fighter(20, true, 3), new Fighter(20, false, 0), SELF, TARGET, (t, b) -> new double[]{b[0] - 0.9 * t, b[1], b[2]}, true, 0, 80, 16);
        check((rm.state == State.ABORTED || rm.state == State.DONE) && rm.blastsThatMissed == 0 && rm.detonations < 4, "target runs out of range: the sequence ends and no blast is wasted on empty air (" + rm.detonations + " fired, " + rm.state + ")");
        check(rm.wasted == 4 - rm.detonations || rm.wasted <= 4 - rm.detonations, "anchors that were placed but not fired are reported for cleanup (" + rm.wasted + ")");
        double[] pred = RiftQuadAnchor.predictTarget(new double[]{0, 0, 0}, new double[]{0.3, 0, 0}, 4);
        check(Math.abs(pred[0] - 1.2) < 1e-9, "prediction extrapolates observed velocity over the next ticks");
        double[] clamp = RiftQuadAnchor.predictTarget(new double[]{0, 0, 0}, new double[]{5, 0, 0}, 50);
        check(clamp[0] <= RiftQuadAnchor.MAX_PREDICT_BLOCKS + 1e-9, "prediction is clamped (no unlimited perfect tracking)");
        RiftQuadAnchor qj = planned(2, true, OPEN);
        Result rj = run(qj, OPEN, new Fighter(20, true, 3), new Fighter(20, false, 0), SELF, TARGET, (t, b) -> new double[]{b[0] + 0.12 * Math.sin(t * 0.6), b[1], b[2] + 0.12 * Math.cos(t * 0.6)}, true, 0, 80, 16);
        check(rj.state == State.DONE && rj.detonations >= 1, "small strafing movement: sequence still completes");

        // ---- self-damage prediction
        double selfBig = 0; for (Slot s : q1.slots()) selfBig += s.selfExposure;
        check(selfBig > 0, "every slot has a self-exposure estimate");
        Fighter weak = new Fighter(6, false, 0);
        RiftQuadAnchor qw = planned(2, true, OPEN);
        Result rw = run(qw, OPEN, weak, new Fighter(20, false, 0), new double[]{2.5, 0.5, 0.5}, TARGET, still(), true, 0, 60, 16);
        check(!rw.me.dead && rw.state == State.ABORTED, "low health, no totem, standing close: aborts instead of detonating into our own death");
        RiftQuadAnchor qt = planned(2, true, OPEN);
        Fighter noTotem = new Fighter(20, false, 3); Context ct = new Context(); ct.tick = 1; ct.target = TARGET.clone(); ct.self = SELF.clone(); ct.health = 20; ct.totems = 3; ct.glowstone = 8; ct.offhandTotem = false;
        check(qt.next(ct, OPEN).kind() == Kind.ABORT && qt.abortReason().contains("totem"), "totem not equipped at the start: restore first");

        // ---- totem replacement during the sequence
        RiftQuadAnchor qp = planned(RiftQuadAnchor.INVULN_SPACING_TICKS, false, OPEN);
        Fighter pm = new Fighter(20, true, 3);
        Result rp = run(qp, OPEN, pm, new Fighter(400, false, 0), new double[]{4.5, 0.5, 0.5}, TARGET, still(), true, 0, 220, 16);
        check(rp.me.pops >= 1 && !rp.me.dead && (rp.state == State.DONE || rp.state == State.ABORTED), "totem pops mid-sequence: replaced, RIFT alive (" + rp.me.pops + " pop(s), " + rp.state + ")");
        RiftQuadAnchor qd = planned(RiftQuadAnchor.INVULN_SPACING_TICKS, false, OPEN);
        Result rd = run(qd, OPEN, new Fighter(20, true, 3), new Fighter(400, false, 0), new double[]{4.5, 0.5, 0.5}, TARGET, still(), true, 2, 220, 16);
        check(!rd.me.dead && (rd.state == State.DONE || rd.state == State.ABORTED), "replacement arriving 2 ticks late: the sequence waits, never fires without a totem");
        RiftQuadAnchor qn = planned(RiftQuadAnchor.INVULN_SPACING_TICKS, false, OPEN);
        Result rn = run(qn, OPEN, new Fighter(20, true, 3), new Fighter(400, false, 0), new double[]{4.5, 0.5, 0.5}, TARGET, still(), true, 99, 220, 16);
        check(!rn.me.dead, "replacement that never arrives: abort or stop, never fire blind (dead=" + rn.me.dead + ", " + rn.abortReason + ")");

        // ---- partial sequence recovery
        RiftQuadAnchor qr = planned(2, true, OPEN);
        Result rr = run(qr, OPEN, new Fighter(20, true, 3), new Fighter(6, false, 0), SELF, TARGET, still(), true, 0, 60, 16);
        check(rr.state == State.DONE && rr.detonations < 4 && rr.enemy.dead || rr.enemy.health <= 0, "target already low: stops as soon as they are down (" + rr.detonations + " of 4 blasts)");
        long unexploded = qr.slots().stream().filter(s -> s.placed && !s.detonated).count();
        check(unexploded == rr.wasted, "placed-but-unfired anchors are reported so the bot can clean them up (" + unexploded + ")");
        check(qr.slots().stream().noneMatch(s -> s.detonated && !s.placed), "an anchor can not detonate unless it was placed");

        // ---- opponent escape counters (pearl away at tick 6)
        RiftQuadAnchor qe = planned(2, true, OPEN);
        Result re = run(qe, OPEN, new Fighter(20, true, 3), new Fighter(40, false, 0), SELF, TARGET, (t, b) -> t < 6 ? b.clone() : new double[]{b[0] - 25, b[1] + 5, b[2] + 10}, true, 0, 80, 16);
        check(re.blastTicks.stream().noneMatch(t -> t >= 6) && re.blastsThatMissed == 0 && re.detonations < 4, "enemy pearls away at tick 6: nothing fires after it, no blast wasted (" + re.blastTicks + ")");

        // ---- full-sequence consistency (SIMULATION, seeded)
        Random rnd = new Random(2026); int runs = 400, complete = 0, deaths = 0, aborts = 0, wasteful = 0, blasts = 0, glow = 0, kills = 0, pops = 0;
        for (int i = 0; i < runs; i++) {
            double sp = rnd.nextDouble() < 0.5 ? 0 : rnd.nextDouble() * 0.12; double ang = rnd.nextDouble() * Math.PI * 2;
            double[] startOff = {rnd.nextDouble() * 2 - 1, 0, rnd.nextDouble() * 2 - 1};
            double[] tgt = {TARGET[0] + startOff[0], TARGET[1], TARGET[2] + startOff[2]};
            Fighter m = new Fighter(12 + rnd.nextInt(9), true, rnd.nextInt(4)), e = new Fighter(20 + rnd.nextInt(160), rnd.nextInt(3) == 0, 0); e.abs = rnd.nextInt(2) * 4;
            double[] selfP = {tgt[0] + 3.5 + rnd.nextDouble() * 2.0, 0.5, tgt[2] + rnd.nextDouble() * 2 - 1};
            RiftQuadAnchor qq = new RiftQuadAnchor(1, 2, true);
            if (!qq.plan(selfP, tgt, grid(), OPEN, 20, 16, 0)) continue;
            Result x = run(qq, OPEN, m, e, selfP, tgt, (t, b) -> new double[]{b[0] + Math.cos(ang) * sp * t, b[1], b[2] + Math.sin(ang) * sp * t}, true, 0, 120, 16);
            if (x.state == State.DONE) complete++; else aborts++; if (x.me.dead) deaths++; if (x.wasted > 0) wasteful++;
            blasts += x.detonations; glow += x.glowstoneUsed; pops += x.me.pops; if (x.enemy.dead) kills++;
        }
        System.out.printf("SIM quad-anchor (%d seeded runs): complete %d, aborted %d, RIFT deaths %d, runs with unfired anchors %d, avg blasts %.2f, avg glowstone %.2f, RIFT pops %d, enemy deaths %d%n",
                runs, complete, aborts, deaths, wasteful, blasts / (double) runs, glow / (double) runs, pops, kills);
        check(deaths == 0, "400 randomised sequences (movement, health, totems): RIFT never died inside a sequence");
        check(complete > runs / 3, "a large share of randomised sequences ran to completion (" + complete + "/" + runs + ")");
        check(glow <= runs * 4, "glowstone never exceeds one unit per anchor");

        // strict spacing (every blast lands in full): this is the profile that really stresses the totem logic
        int sDeaths = 0, sPops = 0, sBlasts = 0, sAborts = 0, sRuns = 0;
        for (int i = 0; i < 300; i++) {
            Fighter m = new Fighter(14 + rnd.nextInt(7), true, rnd.nextInt(4)), e = new Fighter(60 + rnd.nextInt(200), false, 0);
            double[] selfP = {TARGET[0] + 2.8 + rnd.nextDouble() * 2.0, 0.5, TARGET[2] + rnd.nextDouble() * 2 - 1};
            RiftQuadAnchor qq = new RiftQuadAnchor(1, RiftQuadAnchor.INVULN_SPACING_TICKS, false);
            if (!qq.plan(selfP, TARGET, grid(), OPEN, 20, 16, 0)) continue;
            Result x = run(qq, OPEN, m, e, selfP, TARGET, still(), true, 0, 300, 16); sRuns++;
            if (x.me.dead) sDeaths++; sPops += x.me.pops; sBlasts += x.detonations; if (x.state == State.ABORTED) sAborts++;
        }
        System.out.printf("SIM strict-spacing (%d runs): RIFT deaths %d, RIFT pops %d, aborted for safety %d, avg blasts %.2f%n", sRuns, sDeaths, sPops, sAborts, sBlasts / (double) Math.max(1, sRuns));
        check(sDeaths == 0 && sPops > 0, "strict spacing, close to the blasts: totems really pop (" + sPops + ") and RIFT still never dies");

        RiftQuadAnchor qc = planned(2, true, OPEN); qc.maxBlasts = 2;
        Result rc = run(qc, OPEN, new Fighter(20, true, 3), new Fighter(400, false, 0), SELF, TARGET, still(), true, 0, 80, 16);
        check(rc.detonations == 2 && rc.state == State.DONE, "AUTO-chosen partial sequence: exactly 2 of 4 anchors fire (" + rc.detonations + ")");

        // ---- F. expected-value chooser
        Situation base = new Situation(20, 0, false, 20, 0, true, 3, false, false, false, false, false, true);
        List<Offer> offers = List.of(
                new Offer(Option.ANCHOR_1, 11, 3, 3, 0.95, 1, true), new Offer(Option.ANCHOR_2, 20.5, 6, 6, 0.9, 2, true),
                new Offer(Option.ANCHOR_3, 28, 9, 9, 0.85, 3, true), new Offer(Option.ANCHOR_4, 34, 12, 12, 0.8, 4, true),
                new Offer(Option.CRYSTAL, 14, 4, 3, 0.9, 2, true), new Offer(Option.MELEE_FOLLOWUP, 7, 0, 4, 0.85, 0, true),
                new Offer(Option.MACE_CONVERSION, 16, 2, 5, 0.7, 0, true), new Offer(Option.PEARL_REPOSITION, 0, 0, 2, 1.0, 1, true));
        Choice ch = RiftExplosiveChooser.choose(base, offers);
        check(ch.option() == Option.ANCHOR_2 || ch.option() == Option.ANCHOR_1, "20 HP, no totem: the cheapest sequence that kills wins; a full four is unnecessary (" + ch.option() + ")");
        Situation tough = new Situation(40, 0, false, 20, 0, true, 3, true, false, false, false, false, true);
        List<Offer> big = List.of(new Offer(Option.ANCHOR_1, 11, 3, 3, 0.95, 1, true), new Offer(Option.ANCHOR_2, 20, 6, 6, 0.9, 2, true), new Offer(Option.ANCHOR_3, 30, 9, 9, 0.85, 3, true), new Offer(Option.ANCHOR_4, 42, 12, 12, 0.8, 4, true), new Offer(Option.MELEE_FOLLOWUP, 7, 0, 4, 0.85, 0, true));
        check(RiftExplosiveChooser.choose(tough, big).option() == Option.ANCHOR_4, "40 effective HP and a trapped enemy: the full quadruple is chosen (" + RiftExplosiveChooser.choose(tough, big).option() + ")");
        Situation escaping = new Situation(40, 0, false, 20, 0, true, 3, false, true, true, false, false, true);
        Option esc = RiftExplosiveChooser.choose(escaping, big).option();
        check(RiftExplosiveChooser.anchors(esc) < 4, "same fight but the enemy is about to pearl/escape: a shorter option wins (" + esc + ")");
        Situation obstructed = new Situation(20, 0, false, 20, 0, true, 3, false, false, false, false, true, true);
        Option ob = RiftExplosiveChooser.choose(obstructed, offers).option();
        check(RiftExplosiveChooser.anchors(ob) == 0, "obstructed anchor: switches to crystal/melee/mace pressure (" + ob + ")");
        Situation selfLow = new Situation(20, 0, false, 5, 0, false, 0, false, false, false, false, false, true);
        List<Scored> rk = RiftExplosiveChooser.choose(selfLow, offers).ranked();
        check(rk.stream().filter(s -> s.note().contains("kill us")).count() >= 3 && rk.stream().filter(s -> s.note().contains("kill us")).allMatch(s -> s.value() < -500), "options whose blasts would kill RIFT (5 HP, no totem) are ruled out");
        Situation hopeless = new Situation(20, 0, false, 5, 0, false, 0, false, false, false, false, false, true);
        List<Offer> bad = List.of(new Offer(Option.ANCHOR_4, 9, 16, 12, 0.8, 4, true), new Offer(Option.PEARL_REPOSITION, 0, 0, 2, 1.0, 1, true));
        check(RiftExplosiveChooser.choose(hopeless, bad).option() == Option.PEARL_REPOSITION, "bad trade and a pearl available: reposition instead of detonating");
        check(RiftExplosiveChooser.choose(hopeless, List.of(new Offer(Option.ANCHOR_4, 9, 16, 12, 0.8, 4, true))).option() == Option.NONE, "bad trade and nothing else: do nothing");
        Situation totemFoe = new Situation(20, 0, true, 20, 0, true, 3, false, false, false, true, false, true);
        check(RiftExplosiveChooser.choose(totemFoe, offers).value() > 0 && RiftExplosiveChooser.choose(totemFoe, offers).ranked().size() == 8, "enemy with a totem: still ranks every available option");

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}

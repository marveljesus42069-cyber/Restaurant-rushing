import dev.rift.ai.*;
import dev.rift.ai.RiftQuadAnchor.*;
import dev.rift.ai.RiftSubTickEngine.*;
import dev.rift.ai.RiftTotemController.*;
import java.util.*;
import java.util.concurrent.atomic.*;

public class SystemsTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }

    static final World OPEN = new World() {
        public boolean canPlaceAnchor(int x, int y, int z) { return true; }
        public double exposure(double[] f, double[] t) { return 1.0; }
    };

    static int[][] candidates() {
        List<int[]> l = new ArrayList<>();
        for (int x = -2; x <= 3; x++) for (int z = -2; z <= 2; z++) l.add(new int[]{x, 0, z});
        return l.toArray(new int[0][]);
    }

    static Context ctx(long tick) {
        Context c = new Context(); c.tick = tick; c.target = new double[]{0.5, 0.5, 0.5}; c.self = new double[]{4.5, 0.5, 0.5};
        c.health = 20; c.absorption = 0; c.totems = 2; c.glowstone = 8; return c;
    }

    /** Drives the controller like the Minecraft side would, reporting only 'real' world outcomes. */
    static List<String> run(RiftQuadAnchor q, World w, boolean chargeWorks, boolean explodeWorks, int maxTicks, Context base) {
        List<String> log = new ArrayList<>(); List<Long> boomTicks = new ArrayList<>();
        for (long t = 0; t < maxTicks; t++) {
            base.tick = t; Action a = q.next(base, w);
            switch (a.kind()) {
                case PLACE -> q.onPlaced(a.slot(), true, t);
                case CHARGE -> { if (chargeWorks) q.onChargeObserved(a.slot(), 1, t); }
                case DETONATE -> { q.onDetonationObserved(a.slot(), explodeWorks, t); boomTicks.add(t); }
                case ABORT -> { log.add("ABORT:" + a.reason()); return log; }
                default -> { }
            }
            if (q.state() == State.DONE) break;
        }
        for (int i = 1; i < boomTicks.size(); i++) if (boomTicks.get(i) - boomTicks.get(i - 1) < RiftQuadAnchor.INVULN_SPACING_TICKS) log.add("SPACING_VIOLATION");
        log.add("BOOMS:" + boomTicks.size() + ":" + q.state());
        return log;
    }

    public static void main(String[] args) throws Exception {
        // ---- latency
        RiftLatency lat = new RiftLatency();
        for (int i = 1; i <= 100; i++) lat.record(RiftLatency.Cat.DECISION, i * 1_000_000L, i % 3);
        var st = lat.millis(RiftLatency.Cat.DECISION);
        check(st.n() == 100 && Math.abs(st.median() - 50.5) < 1e-9 && st.p95() == 95 && st.max() == 100, "latency avg/median/p95/max computed");
        check(lat.report().contains("DECISION"), "latency report lists measured categories");
        check(RiftLatency.speedBonus(true, false, 5, 40, 0) > RiftLatency.speedBonus(true, false, 30, 40, 0), "faster success scores higher");
        check(RiftLatency.speedBonus(false, false, 1, 40, 0) == 0 && RiftLatency.speedBonus(true, true, 1, 40, 0) < 0, "fast failure or death never earns a bonus");
        check(RiftLatency.speedBonus(true, false, 5, 40, 3) < RiftLatency.speedBonus(true, false, 5, 40, 0), "wasted resources cut the bonus");

        // ---- sub-tick engine
        AtomicInteger ran = new AtomicInteger();
        RiftSubTickEngine e = new RiftSubTickEngine(4, 1000, s -> List.of());
        e.submit(new Request("atk", 600, 10, 1, System.nanoTime(), 7, ran::incrementAndGet));
        e.submit(new Request("atk", 600, 10, 1, System.nanoTime(), 7, ran::incrementAndGet));   // duplicate key
        check(e.queued() == 1 && e.duplicatesDropped.get() == 1, "duplicate action key keeps only the newest");
        check(e.drain(5, 1, 7, 8) == 1 && ran.get() == 1, "valid request executes once on the server tick");
        e.submit(new Request("old", 600, 3, 1, System.nanoTime(), 7, ran::incrementAndGet));
        check(e.drain(9, 1, 7, 8) == 0 && e.staleCancelled.get() == 1, "expired request is cancelled, not run");
        e.submit(new Request("epoch", 600, 99, 1, System.nanoTime(), 7, ran::incrementAndGet));
        check(e.drain(5, 2, 7, 8) == 0, "request from an outdated plan epoch is cancelled");
        e.submit(new Request("target", 600, 99, 2, System.nanoTime(), 7, ran::incrementAndGet));
        check(e.drain(5, 2, 8, 8) == 0, "stale target reference is cancelled");
        int before = ran.get();
        e.submit(new Request("survive", RiftSubTickEngine.Priority.SURVIVAL, 99, 1, System.nanoTime(), 0, ran::incrementAndGet));
        check(e.drain(5, 2, 8, 8) == 1 && ran.get() == before + 1, "survival request survives an epoch change");
        List<String> order = new ArrayList<>();
        e.submit(new Request("low", 200, 99, 2, System.nanoTime(), 0, () -> order.add("low")));
        e.submit(new Request("high", 800, 99, 2, System.nanoTime(), 0, () -> order.add("high")));
        e.drain(5, 2, 0, 8);
        check(order.equals(List.of("high", "low")), "higher priority executes first");
        for (int i = 0; i < 6; i++) e.submit(new Request("k" + i, i * 10, 99, 2, System.nanoTime() + i, 0, () -> { }));
        check(e.queued() == 4 && e.overflowDropped.get() >= 2, "queue is bounded and drops lowest priority");
        e.close();

        AtomicLong evals = new AtomicLong();
        RiftSubTickEngine live = new RiftSubTickEngine(16, 1000, s -> { evals.incrementAndGet(); return List.of(); });
        live.publish(new Snapshot(1, 1, System.nanoTime(), 20, 0, true, 1, 0, 5, true, 1));
        live.start(); Thread.sleep(500); live.close();
        check(live.decisions.get() > 50, "worker thread evaluates many times per second (measured: " + live.metrics() + ")");
        long d1 = live.decisions.get(); Thread.sleep(100);
        check(live.decisions.get() == d1, "worker shuts down cleanly on close");

        // ---- totem controller
        RiftTotemController t = new RiftTotemController();
        Order o = t.evaluate(new View(100, 1, 8, false, 12, 0, false, true));
        check(o.op() == Op.SWAP_TOTEM_TO_OFFHAND && o.inventorySlot() == 12, "pop -> immediate swap order on the same tick");
        t.confirm(101, true); t.evaluate(new View(101, 1, 8, true, 11, 0, false, false));
        check(t.pops == 1 && t.replacements == 1 && t.lastReplaceLatencyTicks <= 1, "single pop replaced within a tick of confirmation");
        t.evaluate(new View(150, 20, 0, false, 3, 0, false, true)); t.confirm(150, true); t.evaluate(new View(150, 20, 0, true, 2, 0, false, false));
        t.evaluate(new View(160, 20, 0, false, 2, 0, false, true)); t.confirm(161, true); t.evaluate(new View(161, 20, 0, true, 1, 0, false, false));
        check(t.pops == 3 && t.replacements == 3, "consecutive pops each replaced");
        check(t.evaluate(new View(200, 10, 0, false, -1, 0, false, false)).op() == Op.NONE, "no spare totem: no fake swap");
        RiftTotemController f = new RiftTotemController();
        for (int i = 0; i < 3; i++) { f.evaluate(new View(10 + i, 5, 0, false, 4, 0, false, false)); f.confirm(10 + i, false); }
        check(f.evaluate(new View(14, 5, 0, false, 4, 0, false, false)).op() == Op.NONE && f.failedReplacements == 3, "failed inventory op is not retried forever");
        RiftTotemController s = new RiftTotemController();
        check(!s.mayLeaveTotem(new View(500, 12, 0, true, 3, 0, true, false)), "no shield swap when health is low");
        check(!s.mayLeaveTotem(new View(500, 20, 0, true, 3, 12, true, false)), "no shield swap with a lethal threat incoming");
        check(s.evaluate(new View(500, 20, 0, false, 3, 0, true, false)).op() == Op.NONE, "calm fight: shield in offhand is allowed");
        check(s.evaluate(new View(500, 6, 0, false, 3, 0, true, false)).op() == Op.SWAP_TOTEM_TO_OFFHAND, "danger forces totem back");
        check(RiftTotemController.sequenceSurvivable(new double[]{12, 12, 12, 12}, 20, 0, 3, 3), "four hits survivable with three totems");
        check(!RiftTotemController.sequenceSurvivable(new double[]{12, 12, 12, 12}, 20, 0, 1, 1), "four hits kill with one totem");
        check(RiftTotemController.simulateSequence(new double[]{30}, 20, 0, 0)[1] == 1, "no totem: lethal hit kills");

        // ---- quadruple anchor
        RiftQuadAnchor q = new RiftQuadAnchor(1);
        check(q.plan(new double[]{4.5, 0.5, 0.5}, new double[]{0.5, 0.5, 0.5}, candidates(), OPEN, 20, 16, 0), "plans four valid anchor positions");
        check(q.slots().size() == 4 && new HashSet<>(q.slots().stream().map(x -> x.x + "," + x.y + "," + x.z).toList()).size() == 4, "four distinct independent slots");
        check(q.slots().stream().map(x -> x.order).sorted().toList().equals(List.of(0, 1, 2, 3)), "detonation order assigned");
        List<String> log = run(q, OPEN, true, true, 300, ctx(0));
        check(log.contains("BOOMS:4:DONE") && !log.contains("SPACING_VIOLATION"), "full sequence: place, charge, verify, 4 spaced detonations: " + log);
        check(q.slots().stream().allMatch(x -> x.placed && x.charge >= 1 && x.detonated), "every slot tracked placed/charged/detonated from world reports");
        // timing: the pipeline fires the first blast almost immediately and finishes bound only by damage immunity
        RiftQuadAnchor qt = new RiftQuadAnchor(1); qt.plan(new double[]{4.5, 0.5, 0.5}, new double[]{0.5, 0.5, 0.5}, candidates(), OPEN, 20, 16, 0);
        long first = -1, lastB = -1; Context tc = ctx(0);
        for (long tk = 0; tk < 200 && qt.state() != State.DONE; tk++) { tc.tick = tk; Action ac = qt.next(tc, OPEN);
            switch (ac.kind()) { case PLACE -> qt.onPlaced(ac.slot(), true, tk); case CHARGE -> qt.onChargeObserved(ac.slot(), 1, tk);
                case DETONATE -> { qt.onDetonationObserved(ac.slot(), true, tk); if (first < 0) first = tk; lastB = tk; } default -> { } } }
        check(first >= 0 && first <= 3, "first detonation within 3 ticks of the plan (was ~9): " + first);
        check(lastB - first == 3 * RiftQuadAnchor.INVULN_SPACING_TICKS, "blasts spaced exactly by the damage-immunity window, total " + lastB + " ticks");

        RiftQuadAnchor q2 = new RiftQuadAnchor(1); q2.plan(new double[]{4.5, 0.5, 0.5}, new double[]{0.5, 0.5, 0.5}, candidates(), OPEN, 20, 16, 0);
        check(run(q2, OPEN, false, true, 300, ctx(0)).stream().anyMatch(x -> x.contains("failed to charge")), "charge never observed -> abort, never assumed");
        RiftQuadAnchor q3 = new RiftQuadAnchor(1); q3.plan(new double[]{4.5, 0.5, 0.5}, new double[]{0.5, 0.5, 0.5}, candidates(), OPEN, 20, 16, 0);
        run(q3, OPEN, true, false, 300, ctx(0));
        check(q3.state() == State.ABORTED && q3.abortReason().contains("did not explode") && q3.slots().stream().noneMatch(x -> x.detonated), "no real explosion -> not counted as detonated, sequence aborts");
        RiftQuadAnchor q4 = new RiftQuadAnchor(1); q4.plan(new double[]{4.5, 0.5, 0.5}, new double[]{0.5, 0.5, 0.5}, candidates(), OPEN, 20, 16, 0);
        Context lethal = ctx(0); lethal.lethalThreat = true;
        check(run(q4, OPEN, true, true, 50, lethal).get(0).contains("lethal"), "imminent lethal threat aborts immediately");
        RiftQuadAnchor q5 = new RiftQuadAnchor(1); q5.plan(new double[]{4.5, 0.5, 0.5}, new double[]{0.5, 0.5, 0.5}, candidates(), OPEN, 20, 16, 0);
        Context noGlow = ctx(0); noGlow.glowstone = 1;
        check(run(q5, OPEN, true, true, 50, noGlow).get(0).contains("Glowstone"), "missing Glowstone aborts");
        RiftQuadAnchor q6 = new RiftQuadAnchor(1); q6.plan(new double[]{4.5, 0.5, 0.5}, new double[]{0.5, 0.5, 0.5}, candidates(), OPEN, 20, 16, 0);
        Context moved = ctx(0); moved.target = new double[]{60, 0.5, 60};
        check(run(q6, OPEN, true, true, 50, moved).get(0).contains("left the effective area"), "target escaping the area aborts");
        RiftQuadAnchor q7 = new RiftQuadAnchor(1); q7.plan(new double[]{4.5, 0.5, 0.5}, new double[]{0.5, 0.5, 0.5}, candidates(), OPEN, 20, 16, 0);
        Context weak = ctx(0); weak.health = 3; weak.totems = 0;
        check(run(q7, OPEN, true, true, 300, weak).stream().anyMatch(x -> x.startsWith("ABORT")), "unsafe self-damage aborts rather than suiciding");
        World blocked = new World() { public boolean canPlaceAnchor(int x, int y, int z) { return false; } public double exposure(double[] a, double[] b) { return 1; } };
        check(!new RiftQuadAnchor(1).plan(new double[]{4.5, 0.5, 0.5}, new double[]{0.5, 0.5, 0.5}, candidates(), blocked, 20, 16, 0), "no valid positions -> plan rejected");
        double[] ev = q.expectedDamage(4, 20, 12, 16, 2), ev1 = q.expectedDamage(1, 20, 12, 16, 2);
        check(ev[0] > ev1[0] && ev[1] > ev1[1], "AUTO can compare 1-anchor vs 4-anchor expected damage");

        // ---- fairness
        check(!RiftFairness.attackAllowed(2.0, false, 1.0, 0.9, true), "cannot attack through walls");
        check(!RiftFairness.attackAllowed(3.5, true, 1.0, 0.9, true), "cannot attack beyond vanilla reach");
        check(!RiftFairness.attackAllowed(2.0, true, 0.4, 0.9, true), "cannot bypass attack cooldown");
        check(!RiftFairness.attackAllowed(2.0, true, 1.0, 0.9, false), "cannot attack without the item");
        check(RiftFairness.attackAllowed(2.9, true, 1.0, 0.9, true), "legitimate attack allowed");
        check(Math.abs(RiftFairness.cooldownTicks(1.6) - 12.5) < 1e-9 && RiftFairness.strength(6, 1.6) < 0.5, "sword cooldown is 12.5 ticks");
        check(RiftFairness.attackAllowed(4.4, true, 1.0, 0.9, true, 4.5) && !RiftFairness.attackAllowed(4.6, true, 1.0, 0.9, true, 4.5), "weapon reach is capped, never unlimited");
        check(RiftFairness.strength(5, RiftFairness.attackSpeedOf("sword")) < 0.9 && RiftFairness.strength(12, RiftFairness.attackSpeedOf("sword")) >= 0.9 && RiftFairness.strength(20, RiftFairness.attackSpeedOf("mace")) < 0.9, "sword recovers in ~12 ticks, mace takes longer");
        check(!RiftFairness.canObserve(10, true, true), "hidden inventory is not observable");
        check(!RiftFairness.canObserve(10, false, false), "cannot observe through walls");
        check(!RiftFairness.canUseItem(0) && RiftFairness.canUseItem(2), "cannot use unavailable inventory items");
        check(RiftFairness.attributesAreVanilla(20, 1.0) && !RiftFairness.attributesAreVanilla(40, 1.0) && !RiftFairness.attributesAreVanilla(20, 6.0), "normal health and base attack damage enforced");
        check(RiftCombatMath.explosionRawDamage(5, 1, 1) > 0, "explosion damage is never ignored by the math layer");

        // fast profile requested for RIFT: place+charge tick, detonate tick, x4 = 8 ticks
        RiftQuadAnchor qf = new RiftQuadAnchor(1, 2, true); qf.plan(new double[]{4.5, 0.5, 0.5}, new double[]{0.5, 0.5, 0.5}, candidates(), OPEN, 20, 16, 0);
        List<String> seq = new ArrayList<>(); long lastF = -1; Context fc = ctx(0);
        for (long tk = 0; tk < 40 && qf.state() != State.DONE; tk++) { fc.tick = tk; Action ac = qf.next(fc, OPEN);
            switch (ac.kind()) { case PLACE_CHARGE -> { qf.onPlaced(ac.slot(), true, tk); qf.onChargeObserved(ac.slot(), 1, tk); seq.add("PC"); }
                case DETONATE -> { qf.onDetonationObserved(ac.slot(), true, tk); seq.add("D"); lastF = tk; } default -> { } } }
        check(seq.equals(List.of("PC", "D", "PC", "D", "PC", "D", "PC", "D")) && lastF == 7, "fast profile: place+charge then detonate, x4, done in 8 ticks (last blast tick " + lastF + ")");
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}

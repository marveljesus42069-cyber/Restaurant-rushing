import dev.rift.ai.*;
import dev.rift.ai.RiftReactionTracker.*;
import dev.rift.ai.RiftComboScheduler.*;
import dev.rift.ai.RiftSubTickEngine.*;
import java.util.*;
import java.util.concurrent.atomic.*;

/** Section 22 (latency), section 23 (sub-tick) and the latency tournament score. Plain Java, no Minecraft. */
public class LatencyTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }
    static final long MS = 1_000_000L;

    public static void main(String[] args) throws Exception {
        // ---- A. reaction chain tracker: each stage gap recorded separately, ms and ticks
        RiftLatency lat = new RiftLatency(); RiftReactionTracker tr = new RiftReactionTracker(lat);
        tr.mark("c1", Kind.CRYSTAL, Stage.OBSERVABLE, 0, 100);
        tr.mark("c1", Kind.CRYSTAL, Stage.DETECTED, 2 * MS, 100);
        tr.mark("c1", Kind.CRYSTAL, Stage.SELECTED, 3 * MS, 100);
        tr.mark("c1", Kind.CRYSTAL, Stage.BEGUN, 50 * MS, 101);
        tr.mark("c1", Kind.CRYSTAL, Stage.EXECUTED, 52 * MS, 101);
        tr.mark("c1", Kind.CRYSTAL, Stage.CONFIRMED, 100 * MS, 102);
        check(tr.complete("c1") && tr.completed == 1, "chain completes on confirmation");
        check(Math.abs(lat.millis(RiftLatency.Cat.THREAT_DETECT).avg() - 2.0) < 1e-9, "threat detection latency = observable -> detected (2 ms)");
        check(Math.abs(lat.millis(RiftLatency.Cat.CHAIN_DECIDE).avg() - 1.0) < 1e-9, "decision latency = detected -> selected (1 ms)");
        check(Math.abs(lat.millis(RiftLatency.Cat.QUEUE_DELAY).avg() - 47.0) < 1e-9 && lat.serverTicks(RiftLatency.Cat.QUEUE_DELAY).avg() == 1.0, "queue delay recorded in ms and ticks");
        check(Math.abs(lat.millis(RiftLatency.Cat.EXECUTE).avg() - 2.0) < 1e-9 && Math.abs(lat.millis(RiftLatency.Cat.CONFIRM).avg() - 48.0) < 1e-9, "execute and confirm stages separate");
        check(Math.abs(lat.millis(RiftLatency.Cat.CRYSTAL_RESPONSE).avg() - 100.0) < 1e-9 && lat.serverTicks(RiftLatency.Cat.CRYSTAL_RESPONSE).avg() == 2.0, "crystal response total = 100 ms / 2 ticks");
        tr.mark("f1", Kind.ANCHOR, Stage.OBSERVABLE, 0, 5); tr.mark("f1", Kind.ANCHOR, Stage.BEGUN, 10 * MS, 5); tr.abandon("f1");
        check(tr.failed == 1 && lat.millis(RiftLatency.Cat.ANCHOR_RESPONSE).n() == 0, "failed reaction is counted, never recorded as a latency");
        tr.mark("s1", Kind.TOTEM, Stage.DETECTED, 5 * MS, 9); tr.mark("s1", Kind.TOTEM, Stage.CONFIRMED, 9 * MS, 9); tr.complete("s1");
        check(lat.millis(RiftLatency.Cat.TOTEM_REPLACE).n() == 1, "skipped stages: the chain still records its total");
        for (int i = 0; i < 200; i++) tr.mark("leak" + i, Kind.GENERIC, Stage.OBSERVABLE, i, i);
        check(tr.openCount() <= 64 && tr.evicted > 0, "open chains are bounded (no leak)");
        check(lat.report().contains("CRYSTAL_RESPONSE") && lat.report().contains("p95"), "report shows average, median, p95, worst");

        // ---- D. combo scheduler
        RiftComboScheduler sc = new RiftComboScheduler();
        int ready = RiftComboScheduler.attackReadyTick(100, 1.6, 0.9);   // sword 1.6/s -> 12.5 ticks, 90% -> 12 ticks
        check(ready == 111 || ready == 112, "predicted cooldown end follows vanilla attack speed (" + ready + ")");
        AtomicBoolean valid = new AtomicBoolean(true);
        sc.enqueue(new Step("hit", Wait.ATTACK_COOLDOWN, ready, "axe", valid::get, null, null), 100);
        Decision d = sc.tick(100);
        check(d.kind() == Act.WAIT && d.step().wait == Wait.ATTACK_COOLDOWN, "never runs before the real cooldown ends");
        d = sc.tick(ready - 2);
        check(d.kind() == Act.PREPARE && "axe".equals(d.step().prepareItem), "prepares the next weapon a few ticks BEFORE it is legal");
        check(sc.tick(ready - 1).kind() == Act.WAIT && sc.prepares == 1, "prepare is issued only once");
        d = sc.tick(ready);
        check(d.kind() == Act.RUN, "runs on the first valid tick (tick " + ready + ")");
        sc.ran(d.step(), ready);
        check(sc.tick(ready + 1).kind() == Act.EMPTY, "queue empty afterwards (no phantom idle work)");

        // obsolete plan cancelled immediately, same tick the next step is considered
        RiftComboScheduler s2 = new RiftComboScheduler(); AtomicBoolean ok2 = new AtomicBoolean(true); List<String> log = new ArrayList<>();
        s2.enqueue(new Step("a", Wait.IMMEDIATE, 0, null, ok2::get, null, null), 0);
        s2.enqueue(new Step("b", Wait.IMMEDIATE, 0, null, null, null, null), 0);
        ok2.set(false);
        d = s2.tick(1);
        check(d.kind() == Act.RUN && d.step().id.equals("b") && s2.cancels == 1, "invalid head is cancelled at once and the next step runs in the same tick");

        // several consecutive ready steps run in ONE tick (equip -> place -> hit), none wasted between stages
        RiftComboScheduler s3 = new RiftComboScheduler();
        for (String id : List.of("equip", "place", "hit")) s3.enqueue(new Step(id, Wait.IMMEDIATE, 0, null, null, null, null), 0);
        List<String> ranIds = new ArrayList<>();
        int n = s3.drain(10, st -> { ranIds.add(st.id); return true; });
        check(n == 3 && ranIds.equals(List.of("equip", "place", "hit")), "immediate stages execute back-to-back in one tick");
        RiftComboScheduler s4 = new RiftComboScheduler();
        for (String id : List.of("equip", "place", "hit")) s4.enqueue(new Step(id, Wait.IMMEDIATE, 0, null, null, null, null), 0);
        s4.drain(10, st -> !st.id.equals("place"));
        check(s4.size() == 0 && s4.cancels == 1, "a failed stage cancels the rest of the combo");

        // event waits: projectile / landing / block-entity / item use are ready ONLY when the game says so
        for (Wait w : List.of(Wait.PROJECTILE, Wait.LANDING, Wait.BLOCK_OR_ENTITY, Wait.ITEM_USE)) {
            RiftComboScheduler s5 = new RiftComboScheduler(); AtomicBoolean cond = new AtomicBoolean(false);
            s5.enqueue(new Step("x", w, 0, null, null, cond::get, null), 0);
            boolean early = s5.tick(50).kind() == Act.RUN; cond.set(true); boolean on = s5.tick(51).kind() == Act.RUN;
            check(!early && on && s5.waitedTicks.get(w) == 1, w + ": waits for the real condition, runs on the first tick it holds");
        }
        // recalculation when the opponent moves
        RiftComboScheduler s6 = new RiftComboScheduler(); AtomicInteger src = new AtomicInteger(120);
        s6.enqueue(new Step("hit", Wait.ATTACK_COOLDOWN, 120, null, null, null, src::get), 100);
        check(s6.tick(110).kind() == Act.WAIT, "waiting while cooldown predicted at 120"); src.set(112);
        check(s6.tick(112).kind() == Act.RUN, "readiness recomputed live: runs at the new earlier tick"); s6.ran(s6.tick(112).step(), 112);
        s6.enqueue(new Step("hit2", Wait.ATTACK_COOLDOWN, 200, null, null, null, () -> -1), 113);
        check(s6.tick(114).kind() == Act.EMPTY && s6.cancels == 1, "recompute returning impossible cancels the step");
        // deferrals: legitimate vs avoidable idle time
        RiftComboScheduler s7 = new RiftComboScheduler();
        s7.deferred(Defer.SURVIVAL_PREEMPT); s7.deferred(Defer.ITEM_USE_LOCK); s7.deferred(Defer.SWITCH_RATE_LIMIT); s7.deferred(Defer.BOT_BUSY);
        check(s7.avoidableIdleTicks() == 2 && s7.report().contains("avoidable idle 2"), "only non-legitimate deferrals count as unnecessary idle time");
        // transition accounting
        RiftComboScheduler s8 = new RiftComboScheduler();
        s8.enqueue(new Step("1", Wait.IMMEDIATE, 0, null, null, null, null), 0); s8.ran(s8.tick(10).step(), 10);
        s8.enqueue(new Step("2", Wait.IMMEDIATE, 0, null, null, null, null), 10); s8.tick(11);
        check(s8.transitions == 1 && s8.averageTransitionTicks() == 1.0, "combo transition delay measured in ticks");

        // ---- I. latency tournament score
        RiftLatencyScore fast = new RiftLatencyScore(), slow = new RiftLatencyScore(), reckless = new RiftLatencyScore(), dead = new RiftLatencyScore();
        fast.record(RiftLatencyScore.Measure.REPLACE_TOTEM, true, false, 0, 0); slow.record(RiftLatencyScore.Measure.REPLACE_TOTEM, true, false, 3, 0);
        reckless.record(RiftLatencyScore.Measure.REPLACE_TOTEM, false, false, 0, 1); dead.record(RiftLatencyScore.Measure.REPLACE_TOTEM, true, true, 0, 0);
        check(fast.total() > slow.total() && slow.total() > 0, "faster successful reaction scores higher");
        check(reckless.total() < 0 && dead.total() < reckless.total(), "fast failure is a penalty, fast death a larger one");
        RiftLatencyScore waste = new RiftLatencyScore(); waste.record(RiftLatencyScore.Measure.RESPOND_CRYSTAL, true, false, 1, 3);
        RiftLatencyScore clean = new RiftLatencyScore(); clean.record(RiftLatencyScore.Measure.RESPOND_CRYSTAL, true, false, 1, 0);
        check(waste.total() < clean.total(), "wasting resources lowers the latency bonus");
        check(new RiftLatencyScore().total() == 0.0, "no samples -> no free bonus");
        RiftLatencyScore spam = new RiftLatencyScore(); for (int i = 0; i < 500; i++) spam.record(RiftLatencyScore.Measure.COMBO_STAGE, true, false, 0, 0);
        check(spam.total() <= RiftLatencyScore.MAX_TOTAL, "bonus is capped; spamming can not run away with the score");
        RiftLatencyScore mix = new RiftLatencyScore(); mix.record(RiftLatencyScore.Measure.SHIELD_PUNISH, true, false, 0, 0); mix.record(RiftLatencyScore.Measure.SHIELD_PUNISH, false, false, 0, 0);
        RiftLatencyScore onlyOk = new RiftLatencyScore(); onlyOk.record(RiftLatencyScore.Measure.SHIELD_PUNISH, true, false, 0, 0);
        check(mix.total() < onlyOk.total(), "failed attempts drag the mean down (attempting sooner never helps if it fails)");

        // ---- 23. threat ledger feeds the engine
        // (ledger itself is tested in TotemTest; here: the brain + engine)
        AtomicInteger totemRuns = new AtomicInteger(), prepRuns = new AtomicInteger();
        RiftSubTickBrain brain = new RiftSubTickBrain(new RiftSubTickBrain.Hooks() {
            public void restoreTotem() { totemRuns.incrementAndGet(); } public void prepareWeapon() { prepRuns.incrementAndGet(); } });
        long now = System.nanoTime();
        Snapshot popped = new Snapshot(10, 1, now, 1.0, 8.0, false, 3, 0, 4, false, 7, true, Long.MAX_VALUE, 5);
        var rs = brain.decide(popped, 0.1);
        check(rs.size() == 1 && rs.get(0).key().equals("survive.totem") && rs.get(0).priority() == Priority.SURVIVAL, "pop with spare -> SURVIVAL totem request");
        Snapshot lethalSoon = new Snapshot(10, 1, now, 20, 0, false, 3, 0, 4, true, 7, false, 20, 0);
        check(!brain.decide(lethalSoon, 0.0).isEmpty(), "predicted lethal impact within 25 ticks -> totem requested BEFORE the hit");
        Snapshot noSpare = new Snapshot(10, 1, now, 1.0, 0, false, 0, 30, 4, false, 7, true, 12, 0);
        check(brain.decide(noSpare, 0.0).isEmpty(), "no spare totem: never requests a swap that can not happen");
        Snapshot equipped = new Snapshot(10, 1, now, 20, 0, true, 3, 0, 4, false, 7, false, Long.MAX_VALUE, 2);
        var prep = brain.decide(equipped, 0.0);
        check(prep.size() == 1 && prep.get(0).key().equals("prepare.weapon") && prep.get(0).priority() == Priority.COMBO, "attack ready in 2 ticks -> prepare weapon at COMBO priority");
        check(brain.decide(new Snapshot(10, 1, now, 20, 0, true, 3, 0, 20, false, 7, false, Long.MAX_VALUE, 2), 0.0).isEmpty(), "no preparation when the enemy is far");
        check(brain.decide(new Snapshot(10, 1, now, 20, 0, true, 3, 0, 4, true, 7, false, Long.MAX_VALUE, 0), 0.0).isEmpty(), "brain never queues attacks itself (no duplicate-swing path)");

        // engine: bounded priority queue, stale cancellation, duplicates, survival priority, stale target, shutdown
        RiftSubTickEngine e = new RiftSubTickEngine(3, 1000, s -> List.of());
        List<String> order = new ArrayList<>();
        e.submit(new Request("low", Priority.MOVE, 99, 1, System.nanoTime(), 0, () -> order.add("low")));
        e.submit(new Request("surv", Priority.SURVIVAL, 99, 1, System.nanoTime(), 0, () -> order.add("surv")));
        e.submit(new Request("combo", Priority.COMBO, 99, 1, System.nanoTime(), 0, () -> order.add("combo")));
        e.drain(5, 1, 0, 10);
        check(order.equals(List.of("surv", "combo", "low")), "survival executes first, then by priority");
        order.clear();
        e.submit(new Request("old", Priority.COMBO, 99, 1, System.nanoTime(), 0, () -> order.add("old")));
        e.submit(new Request("surv", Priority.SURVIVAL, 99, 1, System.nanoTime(), 0, () -> order.add("surv-old-epoch")));
        e.drain(5, 2, 0, 10);
        check(order.equals(List.of("surv-old-epoch")) && e.staleCancelled.get() == 1, "outdated-epoch combo request is cancelled; survival still runs");
        order.clear();
        e.submit(new Request("exp", Priority.COMBO, 4, 2, System.nanoTime(), 0, () -> order.add("exp")));
        e.submit(new Request("tgt", Priority.COMBO, 99, 2, System.nanoTime(), 5, () -> order.add("tgt")));
        e.drain(5, 2, 9, 10);
        check(order.isEmpty(), "expired request and stale target reference are never executed");
        order.clear();
        e.submit(new Request("dup", Priority.COMBO, 99, 2, System.nanoTime(), 0, () -> order.add("1")));
        e.submit(new Request("dup", Priority.COMBO, 99, 2, System.nanoTime(), 0, () -> order.add("2")));
        e.drain(5, 2, 0, 10);
        check(order.equals(List.of("2")) && e.duplicatesDropped.get() >= 1, "one live request per key: newest wins, no duplicate action");
        RiftSubTickEngine small = new RiftSubTickEngine(2, 1000, s -> List.of());
        for (int i = 0; i < 6; i++) small.submit(new Request("k" + i, i == 5 ? Priority.SURVIVAL : Priority.IDLE, 99, 1, System.nanoTime(), 0, () -> {}));
        check(small.queued() == 2 && small.overflowDropped.get() == 4, "queue is bounded; low priority is dropped on overflow");
        AtomicInteger kept = new AtomicInteger();
        RiftSubTickEngine small2 = new RiftSubTickEngine(2, 1000, s -> List.of());
        small2.submit(new Request("a", Priority.SURVIVAL, 99, 1, System.nanoTime(), 0, kept::incrementAndGet));
        for (int i = 0; i < 5; i++) small2.submit(new Request("i" + i, Priority.IDLE, 99, 1, System.nanoTime(), 0, () -> {}));
        small2.drain(1, 1, 0, 10);
        check(kept.get() == 1, "overflow never drops the survival request");

        // live worker: evaluates many times per tick without touching the 'world', measured and shut down cleanly
        AtomicInteger evals = new AtomicInteger(); AtomicInteger offThread = new AtomicInteger();
        Thread main = Thread.currentThread();
        RiftSubTickEngine live = new RiftSubTickEngine(16, 1000, (s, f) -> { evals.incrementAndGet(); if (Thread.currentThread() == main) offThread.incrementAndGet(); return List.of(); });
        live.publish(new Snapshot(1, 1, System.nanoTime(), 20, 0, true, 1, 0, 5, true, 1)); live.start();
        Thread.sleep(400);
        long perSec = live.decisions.get() * 1000 / 400;
        check(live.isRunning() && live.decisions.get() > 50, "worker thread runs continuously (" + perSec + " evaluations/s measured, not a promise)");
        check(offThread.get() == 0, "decisions are computed off the server thread");
        check(live.cacheHits.get() > 0 && evals.get() < live.decisions.get(), "unchanged snapshot in the same quarter-tick is not recomputed (" + evals.get() + " computed of " + live.decisions.get() + ")");
        check(live.metrics().contains("worker CPU") && live.metrics().contains("server-thread exec") && live.metrics().contains("missed deadlines"), "metrics: CPU, server-thread execution delay, missed deadlines, queue delay");
        live.publish(new Snapshot(2, 1, System.nanoTime() , 20, 0, true, 1, 0, 5, true, 1));
        Thread.sleep(40);
        long before = live.decisions.get();
        live.close();
        Thread.sleep(50);
        check(!live.isRunning() && live.decisions.get() - before <= 2 && live.queued() == 0, "close() stops the worker and clears the queue (entity/server unload)");
        // an engine is restartable after close (re-spawn)
        live.start(); Thread.sleep(30); check(live.isRunning() && live.decisions.get() > before, "engine can restart after an unload"); live.close();

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}

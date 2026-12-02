package dev.rift.ai;

import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

/**
 * Sub-tick decision engine (pure Java; never touches Minecraft objects).
 * The server thread publishes an immutable {@link Snapshot}. A worker thread re-evaluates it every few ms and
 * submits {@link Request}s into a bounded priority queue. The server thread drains the queue ON ITS OWN TICK,
 * discarding stale/duplicate requests, then executes whatever survives. Nothing here can mutate the world.
 */
public final class RiftSubTickEngine implements AutoCloseable {
    /** Immutable view of legitimate, observable state. epoch increments whenever the plan's assumptions change. */
    public record Snapshot(long tick, long epoch, long nanos, double selfHealth, double selfAbsorption, boolean offhandTotem,
                           int spareTotems, double incomingThreat, double enemyDistance, boolean attackReady, long targetId,
                           boolean popObserved, long firstLethalTick, int ticksToAttackReady) {
        /** Older shape: no pop, no predicted lethal impact, attack readiness only as a flag. */
        public Snapshot(long tick, long epoch, long nanos, double selfHealth, double selfAbsorption, boolean offhandTotem,
                        int spareTotems, double incomingThreat, double enemyDistance, boolean attackReady, long targetId) {
            this(tick, epoch, nanos, selfHealth, selfAbsorption, offhandTotem, spareTotems, incomingThreat, enemyDistance, attackReady, targetId,
                    false, Long.MAX_VALUE, attackReady ? 0 : 99);
        }
    }

    /** Worker-thread decision. tickFraction = 0..1+ of a 50 ms server tick elapsed since the snapshot was published. */
    @FunctionalInterface public interface Decider { List<Request> decide(Snapshot s, double tickFraction); }

    /** priority: higher first. expiresTick: last server tick it may run. epoch: snapshot epoch it was derived from. */
    public record Request(String key, int priority, long expiresTick, long epoch, long createdNanos, long targetId, Runnable action) {}

    private final int capacity; private final long intervalNanos;
    private final PriorityQueue<Request> queue = new PriorityQueue<>((a, b) -> b.priority() != a.priority() ? Integer.compare(b.priority(), a.priority()) : Long.compare(a.createdNanos(), b.createdNanos()));
    private final Object lock = new Object();
    private volatile Snapshot snapshot;
    private volatile boolean running;
    private Thread worker;
    private final Decider decider;
    private static final long TICK_NANOS = 50_000_000L;
    private static final java.lang.management.ThreadMXBean MX = java.lang.management.ManagementFactory.getThreadMXBean();

    // metrics
    public final AtomicLong decisions = new AtomicLong(), staleCancelled = new AtomicLong(), duplicatesDropped = new AtomicLong(),
            overflowDropped = new AtomicLong(), executed = new AtomicLong(), missedDeadlines = new AtomicLong(),
            maxComputeNanos = new AtomicLong(), totalComputeNanos = new AtomicLong(), maxQueueDelayNanos = new AtomicLong(),
            cacheHits = new AtomicLong(), serverExecNanos = new AtomicLong(), maxServerExecNanos = new AtomicLong(), drains = new AtomicLong(),
            totalQueueDelayNanos = new AtomicLong(), workerCpuNanos = new AtomicLong();
    private volatile long startedNanos;

    public RiftSubTickEngine(int capacity, long intervalMicros, Function<Snapshot, List<Request>> decider) {
        this(capacity, intervalMicros, (Decider) (s, f) -> decider.apply(s));
    }

    public RiftSubTickEngine(int capacity, long intervalMicros, Decider decider) {
        this.capacity = capacity; this.intervalNanos = intervalMicros * 1000L; this.decider = decider;
    }

    public boolean isRunning() { return running; }

    /** Server thread: publish the newest observation. */
    public void publish(Snapshot s) { snapshot = s; }

    public synchronized void start() {
        if (running) return;
        running = true; startedNanos = System.nanoTime();
        worker = new Thread(this::loop, "rift-subtick"); worker.setDaemon(true); worker.start();
    }

    private void loop() {
        Snapshot lastSnap = null; long lastBucket = -1; long next = System.nanoTime();
        final boolean cpuOk = MX.isCurrentThreadCpuTimeSupported();
        while (running) {
            Snapshot s = snapshot;
            if (s != null) {
                // Time since the server thread published this snapshot, as a fraction of a tick. Predictions are extrapolated with it,
                // so re-evaluating inside one tick is meaningful. The same snapshot in the same quarter-tick is NOT recomputed.
                double frac = Math.max(0.0, (System.nanoTime() - s.nanos()) / (double) TICK_NANOS);
                long bucket = (long) (frac * 4.0);
                if (s == lastSnap && bucket == lastBucket) cacheHits.incrementAndGet();
                else {
                    long t0 = System.nanoTime();
                    List<Request> out = decider.decide(s, frac);
                    long dt = System.nanoTime() - t0;
                    totalComputeNanos.addAndGet(dt); maxComputeNanos.accumulateAndGet(dt, Math::max);
                    if (out != null) for (Request r : out) submit(r);
                    lastSnap = s; lastBucket = bucket;
                }
                decisions.incrementAndGet();
            }
            if (cpuOk) workerCpuNanos.set(MX.getCurrentThreadCpuTime());
            next += intervalNanos;
            long sleep = next - System.nanoTime();
            if (sleep > 0) { try { Thread.sleep(sleep / 1_000_000, (int) (sleep % 1_000_000)); } catch (InterruptedException e) { return; } }
            else { missedDeadlines.incrementAndGet(); next = System.nanoTime(); }
        }
    }

    /** Bounded insert: one live request per key (newest wins), lowest priority dropped on overflow. */
    public void submit(Request r) {
        synchronized (lock) {
            Iterator<Request> it = queue.iterator();
            while (it.hasNext()) if (it.next().key().equals(r.key())) { it.remove(); duplicatesDropped.incrementAndGet(); break; }
            queue.add(r);
            if (queue.size() > capacity) {
                Request worst = null; for (Request q : queue) if (worst == null || q.priority() < worst.priority()
                        || (q.priority() == worst.priority() && q.createdNanos() < worst.createdNanos())) worst = q;
                queue.remove(worst); overflowDropped.incrementAndGet();
            }
        }
    }

    /**
     * SERVER THREAD ONLY. Pops requests in priority order, runs the valid ones and returns how many ran.
     * Anything whose epoch/target no longer matches the current state, or that expired, is cancelled unexecuted.
     * maxPerTick bounds work; at most one request per key runs per call (duplicate-attack guard).
     */
    public int drain(long currentTick, long currentEpoch, long currentTargetId, int maxPerTick) {
        List<Request> batch; drains.incrementAndGet();
        synchronized (lock) { batch = new ArrayList<>(queue); queue.clear(); }
        batch.sort((a, b) -> Integer.compare(b.priority(), a.priority()));
        int ran = 0; Set<String> seen = new HashSet<>(); long now = System.nanoTime();
        for (Request r : batch) {
            boolean stale = r.expiresTick() < currentTick || (r.epoch() != currentEpoch && r.priority() < Priority.SURVIVAL)
                    || (r.targetId() != 0 && r.targetId() != currentTargetId);
            if (stale) { staleCancelled.incrementAndGet(); continue; }
            if (!seen.add(r.key()) || ran >= maxPerTick) { if (ran >= maxPerTick) { synchronized (lock) { queue.add(r); } } continue; }
            long qd = now - r.createdNanos();
            maxQueueDelayNanos.accumulateAndGet(qd, Math::max); totalQueueDelayNanos.addAndGet(qd);
            long e0 = System.nanoTime();
            try { r.action().run(); } finally { long de = System.nanoTime() - e0; serverExecNanos.addAndGet(de); maxServerExecNanos.accumulateAndGet(de, Math::max); }
            ran++; executed.incrementAndGet();
        }
        return ran;
    }

    public static final class Priority { public static final int SURVIVAL = 1000, DEFENSE = 800, PUNISH = 600, COMBO = 400, MOVE = 200, IDLE = 0; }

    public int queued() { synchronized (lock) { return queue.size(); } }

    public String metrics() {
        long n = Math.max(1, decisions.get() - cacheHits.get());
        double secs = Math.max(0.001, (System.nanoTime() - startedNanos) / 1e9);
        long ex = Math.max(1, executed.get());
        return String.format("evaluations %d (%.0f/s, %d recomputed, %d unchanged), compute avg %.3fms max %.3fms, queue delay avg %.2fms max %.2fms, server-thread exec avg %.3fms max %.3fms, "
                        + "executed %d, stale cancelled %d, duplicates %d, overflow %d, missed deadlines %d, worker CPU %.1f%%",
                decisions.get(), decisions.get() / secs, decisions.get() - cacheHits.get(), cacheHits.get(),
                totalComputeNanos.get() / n / 1e6, maxComputeNanos.get() / 1e6,
                totalQueueDelayNanos.get() / ex / 1e6, maxQueueDelayNanos.get() / 1e6, serverExecNanos.get() / ex / 1e6, maxServerExecNanos.get() / 1e6,
                executed.get(), staleCancelled.get(), duplicatesDropped.get(), overflowDropped.get(), missedDeadlines.get(),
                100.0 * workerCpuNanos.get() / 1e9 / secs);
    }

    @Override public synchronized void close() {
        running = false;
        if (worker != null) { worker.interrupt(); try { worker.join(500); } catch (InterruptedException ignored) { } worker = null; }
        synchronized (lock) { queue.clear(); }
    }
}

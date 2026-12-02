package dev.rift.ai;

import java.util.*;

/**
 * Reaction-chain tracker (pure). One chain per threat/opportunity, stamped as it moves through
 * OBSERVABLE (the world made it visible) -> DETECTED -> SELECTED (a response was chosen) -> BEGUN -> EXECUTED -> CONFIRMED
 * (the game showed the result). Every stage gap is recorded separately in milliseconds AND server ticks.
 *
 * Only chains that end in a CONFIRMED success are recorded: a failed or abandoned reaction is counted but never feeds the
 * latency statistics, so being fast and wrong can not improve the numbers.
 */
public final class RiftReactionTracker {
    public enum Stage { OBSERVABLE, DETECTED, SELECTED, BEGUN, EXECUTED, CONFIRMED }
    public enum Kind { PROJECTILE, TOTEM, CRYSTAL, ANCHOR, MACE, PEARL, DEFENSIVE_MOVE, COMBO, ATTACK, WEAPON_SWITCH, GENERIC }

    private static final int MAX_OPEN = 64;

    private static final class Chain {
        final Kind kind; final long[] nanos = new long[Stage.values().length], ticks = new long[Stage.values().length];
        final boolean[] set = new boolean[Stage.values().length];
        Chain(Kind k) { kind = k; }
    }

    private final RiftLatency sink;
    private final LinkedHashMap<String, Chain> open = new LinkedHashMap<>();
    public int completed, failed, evicted, outOfOrder;

    public RiftReactionTracker(RiftLatency sink) { this.sink = sink; }

    /** Stamp a stage. The first stamp of a stage wins (a later duplicate is ignored, never overwritten). */
    public synchronized void mark(String id, Kind kind, Stage stage, long nanos, long tick) {
        Chain c = open.get(id);
        if (c == null) {
            if (open.size() >= MAX_OPEN) { Iterator<String> it = open.keySet().iterator(); it.next(); it.remove(); evicted++; }
            c = new Chain(kind); open.put(id, c);
        }
        int i = stage.ordinal();
        if (c.set[i]) return;
        for (int j = i + 1; j < c.set.length; j++) if (c.set[j]) { outOfOrder++; break; }
        c.set[i] = true; c.nanos[i] = nanos; c.ticks[i] = tick;
    }

    public synchronized boolean isOpen(String id) { return open.containsKey(id); }
    public synchronized int openCount() { return open.size(); }

    /** The reaction was confirmed by the game. Records every stage gap and the onset-to-last-stage total. */
    public synchronized boolean complete(String id) {
        Chain c = open.remove(id); if (c == null) return false;
        int prev = -1, first = -1, last = -1;
        for (int i = 0; i < c.set.length; i++) if (c.set[i]) {
            if (first < 0) first = i; last = i;
            if (prev >= 0) record(gapCat(Stage.values()[prev], Stage.values()[i]), c, prev, i);
            prev = i;
        }
        if (first >= 0 && last > first) record(totalCat(c.kind), c, first, last);
        completed++;
        return true;
    }

    /** The reaction failed or was cancelled: counted, never recorded as a latency. */
    public synchronized void abandon(String id) { if (open.remove(id) != null) failed++; }

    private void record(RiftLatency.Cat cat, Chain c, int a, int b) {
        long dn = Math.max(0, c.nanos[b] - c.nanos[a]); int dt = (int) Math.max(0, c.ticks[b] - c.ticks[a]);
        sink.record(cat, dn, dt);
    }

    static RiftLatency.Cat gapCat(Stage from, Stage to) {
        if (from == Stage.OBSERVABLE) return RiftLatency.Cat.THREAT_DETECT;       // onset -> noticed (also when stages are skipped)
        if (from == Stage.DETECTED) return RiftLatency.Cat.CHAIN_DECIDE;
        if (from == Stage.SELECTED) return RiftLatency.Cat.QUEUE_DELAY;
        if (from == Stage.BEGUN) return RiftLatency.Cat.EXECUTE;
        return RiftLatency.Cat.CONFIRM;
    }

    static RiftLatency.Cat totalCat(Kind k) {
        return switch (k) {
            case PROJECTILE -> RiftLatency.Cat.PROJECTILE_REACT; case TOTEM -> RiftLatency.Cat.TOTEM_REPLACE;
            case CRYSTAL -> RiftLatency.Cat.CRYSTAL_RESPONSE; case ANCHOR -> RiftLatency.Cat.ANCHOR_RESPONSE;
            case MACE -> RiftLatency.Cat.MACE_REACT; case PEARL -> RiftLatency.Cat.PEARL_REACT;
            case DEFENSIVE_MOVE -> RiftLatency.Cat.DEFENSIVE_MOVE; case COMBO -> RiftLatency.Cat.COMBO_TRANSITION;
            case ATTACK -> RiftLatency.Cat.ATTACK_INIT; case WEAPON_SWITCH -> RiftLatency.Cat.WEAPON_SWITCH;
            case GENERIC -> RiftLatency.Cat.DECISION;
        };
    }
}

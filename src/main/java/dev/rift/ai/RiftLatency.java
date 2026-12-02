package dev.rift.ai;

import java.util.*;

/** Latency recorder (pure Java). Stores ticks and nanoseconds per category in bounded ring buffers. */
public final class RiftLatency {
    public enum Cat { THREAT_DETECT, DECISION, WEAPON_SWITCH, ATTACK_INIT, PROJECTILE_REACT, TOTEM_REPLACE, CRYSTAL_RESPONSE,
        ANCHOR_RESPONSE, MACE_REACT, PEARL_REACT, DEFENSIVE_MOVE, COMBO_TRANSITION, IDLE_WASTE,
        /** Stage durations of one reaction chain (see RiftReactionTracker). DECISION above is whole-tick processing time. */
        CHAIN_DECIDE, QUEUE_DELAY, EXECUTE, CONFIRM }
    private static final int CAP = 1024;

    private static final class Ring {
        final double[] v = new double[CAP]; int n, head;
        synchronized void add(double x) { v[head] = x; head = (head + 1) % CAP; if (n < CAP) n++; }
        synchronized double[] sorted() { double[] c = Arrays.copyOf(v, n); Arrays.sort(c); return c; }
    }
    private final EnumMap<Cat, Ring> ms = new EnumMap<>(Cat.class), ticks = new EnumMap<>(Cat.class);

    public RiftLatency() { for (Cat c : Cat.values()) { ms.put(c, new Ring()); ticks.put(c, new Ring()); } }

    public void record(Cat c, long nanos, int serverTicks) { ms.get(c).add(nanos / 1_000_000.0); ticks.get(c).add(serverTicks); }

    public record Stats(int n, double avg, double median, double p95, double max) {}

    private static Stats stats(double[] s) {
        if (s.length == 0) return new Stats(0, 0, 0, 0, 0);
        double sum = 0; for (double d : s) sum += d;
        int p95i = Math.min(s.length - 1, (int) Math.ceil(0.95 * s.length) - 1);
        double med = s.length % 2 == 1 ? s[s.length / 2] : (s[s.length / 2 - 1] + s[s.length / 2]) / 2;
        return new Stats(s.length, sum / s.length, med, s[p95i], s[s.length - 1]);
    }
    public Stats millis(Cat c) { return stats(ms.get(c).sorted()); }
    public Stats serverTicks(Cat c) { return stats(ticks.get(c).sorted()); }

    /** Text for /rift latency. Reports only what was actually measured. */
    public String report() {
        StringBuilder sb = new StringBuilder("RIFT latency (measured):");
        for (Cat c : Cat.values()) {
            Stats m = millis(c); if (m.n() == 0) continue;
            Stats t = serverTicks(c);
            sb.append(String.format("%n%s n=%d avg %.2fms med %.2fms p95 %.2fms max %.2fms | ticks avg %.1f p95 %.1f max %.0f",
                    c, m.n(), m.avg(), m.median(), m.p95(), m.max(), t.avg(), t.p95(), t.max()));
        }
        return sb.toString();
    }

    /**
     * Tournament speed bonus. Speed only counts when the action SUCCEEDED, the fighter survived, and nothing
     * was wasted; failures and deaths can never score better for being fast.
     */
    public static double speedBonus(boolean success, boolean died, int ticksTaken, int benchmarkTicks, int resourcesWasted) {
        if (!success || died) return died ? -30.0 : 0.0;
        double f = Math.max(0.0, Math.min(1.0, (double) (benchmarkTicks - ticksTaken) / Math.max(1, benchmarkTicks)));
        return Math.max(0.0, 10.0 * f - resourcesWasted * 4.0);
    }
}

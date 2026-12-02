package dev.rift.ai;

import java.util.*;

/**
 * Latency part of the tournament score (pure). Seven measured reactions, each with a benchmark in server ticks.
 * A reaction only earns a bonus when it SUCCEEDED, RIFT SURVIVED it and nothing was WASTED; any failed attempt costs a
 * penalty instead, so trying sooner can never beat doing it right.
 */
public final class RiftLatencyScore {
    public enum Measure { PUNISH_EXPOSED, REPLACE_TOTEM, RESPOND_CRYSTAL, ESCAPE_EXPLOSION, MACE_COUNTER, SHIELD_PUNISH, COMBO_STAGE }

    /** Benchmark ticks: at or above this the bonus is 0; 0 ticks earns the maximum. */
    private static int benchmark(Measure m) {
        return switch (m) { case PUNISH_EXPOSED -> 8; case REPLACE_TOTEM -> 4; case RESPOND_CRYSTAL -> 10; case ESCAPE_EXPLOSION -> 12;
            case MACE_COUNTER -> 12; case SHIELD_PUNISH -> 8; case COMBO_STAGE -> 6; };
    }

    public static final double MAX_TOTAL = 30.0, MIN_TOTAL = -30.0, FAIL_PENALTY = 1.5;
    private final EnumMap<Measure, double[]> sums = new EnumMap<>(Measure.class);   // {bonus total, successes, failures, ticks total}

    public RiftLatencyScore() { for (Measure m : Measure.values()) sums.put(m, new double[4]); }

    public void record(Measure m, boolean success, boolean diedDuring, int ticksTaken, int resourcesWasted) {
        double[] a = sums.get(m);
        if (success && !diedDuring) { a[0] += RiftLatency.speedBonus(true, false, ticksTaken, benchmark(m), resourcesWasted); a[1]++; a[3] += ticksTaken; }
        else { a[0] += diedDuring ? -6.0 : -FAIL_PENALTY; a[2]++; }
    }

    /** Mean per-measure bonus, summed over measures that have samples, clamped. No samples -> 0 (never a free bonus). */
    public double total() {
        double t = 0;
        for (double[] a : sums.values()) { double n = a[1] + a[2]; if (n > 0) t += a[0] / n; }
        return Math.max(MIN_TOTAL, Math.min(MAX_TOTAL, t));
    }

    public int successes(Measure m) { return (int) sums.get(m)[1]; }
    public int failures(Measure m) { return (int) sums.get(m)[2]; }
    public double meanTicks(Measure m) { double[] a = sums.get(m); return a[1] == 0 ? Double.NaN : a[3] / a[1]; }

    public String report() {
        StringBuilder sb = new StringBuilder(String.format("latency score %.1f", total()));
        for (Measure m : Measure.values()) { double[] a = sums.get(m); if (a[1] + a[2] == 0) continue;
            sb.append(String.format(" | %s ok %d fail %d mean %.1ft", m, (int) a[1], (int) a[2], meanTicks(m))); }
        return sb.toString();
    }
}

package dev.rift.ai;

import java.util.List;

/**
 * Target choice against several enemies (pure). Kills weak, close, attacking enemies first so fewer swords hit him,
 * and keeps the current target unless another is clearly better (no flip-flopping). Only visible information is used.
 */
public final class RiftCrowd {
    private RiftCrowd() {}
    public record Foe(int id, double dist, double healthFrac, boolean attackingMe) {}
    public static final double MAX_RANGE = 8.0, STICKY_BONUS = 2.0;

    public static double score(Foe f, int currentId) {
        double s = -0.6 * f.dist() + 5.0 * (1.0 - f.healthFrac()) + (f.attackingMe() ? 1.5 : 0.0);
        if (f.dist() <= 3.2) s += 1.0;                 // already in reach: no wasted walking
        if (f.id() == currentId) s += STICKY_BONUS;
        return s;
    }

    /** @return id of the best foe within range, or currentId if none is in range. */
    public static int pick(List<Foe> foes, int currentId) {
        int best = currentId; double bestScore = -1e18;
        for (Foe f : foes) {
            if (f.dist() > MAX_RANGE) continue;
            double s = score(f, currentId);
            if (s > bestScore) { bestScore = s; best = f.id(); }
        }
        return best;
    }

    /** How many foes are close enough to hit him right now. Used for survival decisions. */
    public static int pressure(List<Foe> foes) { int n = 0; for (Foe f : foes) if (f.dist() <= 4.0) n++; return n; }
}

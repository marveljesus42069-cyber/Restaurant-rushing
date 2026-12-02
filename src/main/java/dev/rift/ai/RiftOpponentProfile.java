package dev.rift.ai;

import java.util.*;

/**
 * Rolling behaviour model of one opponent. Pure Java (no Minecraft types).
 * Every belief is an exponentially-decayed estimate with a confidence, so one observation is never a
 * permanent habit and old data fades when the opponent changes strategy.
 */
public final class RiftOpponentProfile {
    /** Ticks for a belief's weight to halve. */
    private static final double HALF_LIFE = 200.0;
    private static final double MIN_CONFIDENCE_TO_ACT = 0.45;

    private static final class Belief {
        double weight;      // decayed observation mass
        double value;       // decayed weighted mean
        long lastTick;
        void observe(double v, long now) {
            decay(now);
            double w = 1.0;
            value = (value * weight + v * w) / (weight + w);
            weight += w; lastTick = now;
        }
        void decay(long now) {
            if (lastTick == 0 && weight == 0) { lastTick = now; return; }
            double f = Math.pow(0.5, (now - lastTick) / HALF_LIFE);
            weight *= f; lastTick = now;
        }
        /** Confidence grows with decayed sample mass: ~0.5 at 3 samples, ~0.8 at 8. */
        double confidence(long now) {
            double f = Math.pow(0.5, (now - lastTick) / HALF_LIFE);
            double w = weight * f; return w / (w + 3.0);
        }
    }

    private final Map<String, Belief> beliefs = new HashMap<>();
    private long now;
    private int lastStrafeSign;

    public void tick(long gameTick) { now = gameTick; }

    private Belief b(String k) { return beliefs.computeIfAbsent(k, x -> new Belief()); }

    // ---- observations --------------------------------------------------------------------
    /** sign: +1 strafes to their right, -1 left. A change of direction after being hit is recorded separately. */
    public void observeStrafe(int sign) { if (sign == 0) return; b("strafeSign").observe(sign, now); lastStrafeSign = sign; }
    public void observeStrafeAfterHit(boolean changedDirection) { b("flipAfterHit").observe(changedDirection ? 1 : 0, now); }
    public void observeShield(boolean blocking) { b("shieldUp").observe(blocking ? 1 : 0, now); }
    public void observeShieldDropAfterTicks(double ticks) { b("shieldHoldTicks").observe(ticks, now); }
    public void observeRange(double dist) { b("range").observe(dist, now); }
    public void observeAttackGap(double ticks) { b("attackGap").observe(ticks, now); }
    public void observeJump(boolean jumped) { b("jumpRate").observe(jumped ? 1 : 0, now); }
    public void observeWaitsForFirstHit(boolean waited) { b("waitsFirst").observe(waited ? 1 : 0, now); }
    public void observePearl(boolean used) { b("pearl").observe(used ? 1 : 0, now); }
    public void observeRetreatToHeal(boolean retreated) { b("healRetreat").observe(retreated ? 1 : 0, now); }
    public void observeCrystalPlacement(boolean placed) { b("crystals").observe(placed ? 1 : 0, now); }
    public void observeMaceLaunch(boolean launched) { b("maceLaunch").observe(launched ? 1 : 0, now); }

    // ---- predictions ---------------------------------------------------------------------
    public double confidence(String key) { Belief x = beliefs.get(key); return x == null ? 0 : x.confidence(now); }

    private boolean confident(String key) { return confidence(key) >= MIN_CONFIDENCE_TO_ACT; }

    /** Predicted strafe sign (+1/-1), or 0 when there is no reliable pattern. */
    public int predictedStrafe() {
        Belief s = beliefs.get("strafeSign");
        if (s == null || !confident("strafeSign")) return 0;
        // value is a decayed mean of ±1: near ±1 means a consistent direction, near 0 means irregular
        double v = s.value;
        if (Math.abs(v) < 0.4) return 0;
        Belief flip = beliefs.get("flipAfterHit");
        if (flip != null && confident("flipAfterHit") && flip.value > 0.7) return -lastStrafeSign; // reverses after hits
        return v > 0 ? 1 : -1;
    }

    /** True when the opponent tends to shield-hold; drives axe pressure. */
    public boolean isShieldUser() { Belief s = beliefs.get("shieldUp"); return s != null && confident("shieldUp") && s.value > 0.45; }
    public boolean waitsForFirstHit() { Belief s = beliefs.get("waitsFirst"); return s != null && confident("waitsFirst") && s.value > 0.6; }
    public boolean usesPearls() { Belief s = beliefs.get("pearl"); return s != null && confident("pearl") && s.value > 0.3; }
    public boolean retreatsToHeal() { Belief s = beliefs.get("healRetreat"); return s != null && confident("healRetreat") && s.value > 0.5; }
    public boolean spamsCrystals() { Belief s = beliefs.get("crystals"); return s != null && confident("crystals") && s.value > 0.4; }
    public boolean launchesForMace() { Belief s = beliefs.get("maceLaunch"); return s != null && confident("maceLaunch") && s.value > 0.3; }
    public double preferredRange(double fallback) { Belief s = beliefs.get("range"); return s != null && confident("range") ? s.value : fallback; }
    public double typicalShieldHold(double fallback) { Belief s = beliefs.get("shieldHoldTicks"); return s != null && confident("shieldHoldTicks") ? s.value : fallback; }

    /** Drop everything (call when the opponent clearly switched to a different style, e.g. new kit). */
    public void reset() { beliefs.clear(); lastStrafeSign = 0; }

    /** Compact serialisation so profiles can persist across fights. Confidence naturally decays on reload. */
    public String serialize() {
        StringBuilder sb = new StringBuilder();
        beliefs.forEach((k, v) -> sb.append(k).append('=').append(v.value).append(',').append(v.weight).append(',').append(v.lastTick).append(';'));
        return sb.toString();
    }

    public void deserialize(String s) {
        beliefs.clear();
        if (s == null || s.isBlank()) return;
        for (String e : s.split(";")) {
            try {
                String[] kv = e.split("="); String[] v = kv[1].split(",");
                Belief b = new Belief(); b.value = Double.parseDouble(v[0]); b.weight = Double.parseDouble(v[1]); b.lastTick = Long.parseLong(v[2]);
                beliefs.put(kv[0], b);
            } catch (RuntimeException ignored) { }
        }
    }
}

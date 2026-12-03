package dev.rift.ai;

/**
 * Picks the melee item to hold for the next hit (pure Java). One decision covers attribute swap, breach swap,
 * and stun slam: every candidate is scored by the damage vanilla formulas would give THIS tick, using
 * the shared attack-cooldown ticker (an item whose cooldown has recovered can hit even if another item just hit).
 * It only chooses among items RIFT really carries and attacks that pass the reach/cooldown gates; it grants nothing.
 *
 * ASSUMED (unverified against 26.2): Breach = 15% armor effectiveness per level,
 * mace smash bonus not scaled by cooldown, stun slam window length. Change them here if a build shows otherwise.
 */
public final class RiftSwapPlanner {
    private RiftSwapPlanner() {}
    public enum Pick { SWORD, AXE, MACE }

    public static final double BASE = 1.0, SWORD_DMG = BASE + 7.0 + 3.0 /* Sharpness V */, AXE_DMG = BASE + 9.0,
            MACE_DMG = BASE + 6.0;
    public static final int BREACH_LEVEL = 4, STUN_SLAM_WINDOW = 14;
    /**
     * A falling mace smash may swing before the mace's own cooldown has recovered: the smash bonus is not scaled by the
     * cooldown (the base damage still is, see expected()), so the cooldown only limits hits on the ground. ASSUMED from the
     * vanilla attack formula, not yet measured on 26.2. Turn off with -Drift.smashAnyCooldown=false.
     */
    public static final boolean SMASH_IGNORES_COOLDOWN = !"false".equals(System.getProperty("rift.smashAnyCooldown"));
    public static final double MIN_STRENGTH = 0.9, MELEE_REACH = 3.0;

    public record Situation(boolean targetBlocking, double fallDistance, boolean falling, double reach,
                            double targetArmor, double targetToughness, double targetHealth,
                            double ticksSinceLastHit, boolean stunSlamWindow,
                            boolean hasAxe, boolean hasMace) {}

    public record Choice(Pick pick, double expectedDamage, String why) {}

    public static double speedOf(Pick p) {
        return RiftFairness.attackSpeedOf(switch (p) { case SWORD -> "sword"; case AXE -> "axe"; case MACE -> "mace"; });
    }

    public static double strength(Pick p, double ticksSinceLastHit) { return RiftFairness.strength(ticksSinceLastHit, speedOf(p)); }

    /** Vanilla scaling of the base damage by cooldown: 0.2 + s^2 * 0.8. */
    public static double cooldownScale(double s) { return 0.2 + s * s * 0.8; }

    public static double smashBonus(Situation s) {
        return RiftCombatMath.maceSmashPossible(s.fallDistance(), false, false, false, false)
                ? RiftCombatMath.maceBonusDamage(s.fallDistance(), 0) : 0.0;
    }

    /** Expected damage of one hit with this item right now; 0 when the shield would absorb it. */
    public static double expected(Pick p, Situation s) {
        double str = strength(p, s.ticksSinceLastHit());
        double base = switch (p) { case SWORD -> SWORD_DMG; case AXE -> AXE_DMG; case MACE -> MACE_DMG; };
        double armor = s.targetArmor(), tough = s.targetToughness();
        double bonus = 0.0;
        if (p == Pick.MACE) {
            bonus = smashBonus(s);
            armor *= 1.0 - 0.15 * BREACH_LEVEL;      // Breach: less armor effectiveness (ASSUMED 15% per level)
            tough *= 1.0 - 0.15 * BREACH_LEVEL;
        }
        double raw = base * cooldownScale(str) + bonus;
        double dmg = RiftCombatMath.afterArmor(raw, armor, tough);
        if (s.targetBlocking() && p != Pick.AXE) return 0.0;
        if (s.targetBlocking()) {                     // axe disables the shield: damage is blocked now, the value is the follow-up
            double follow = s.hasMace() && s.falling() ? RiftCombatMath.afterArmor(MACE_DMG + smashBonus(s), armor * 0.4, tough * 0.4) : 5.0;
            return follow * 0.9;
        }
        return dmg;
    }

    private static boolean usable(Pick p, Situation s) {
        if (p == Pick.AXE && !s.hasAxe()) return false;
        if (p == Pick.MACE && !s.hasMace()) return false;
        if (s.reach() > MELEE_REACH) return false;
        boolean stunSlam = p == Pick.MACE && s.stunSlamWindow() && s.falling() && smashBonus(s) > 0;
        boolean freeSmash = SMASH_IGNORES_COOLDOWN && p == Pick.MACE && s.falling() && smashBonus(s) > 0;
        return stunSlam || freeSmash || strength(p, s.ticksSinceLastHit()) >= MIN_STRENGTH;
    }

    /** @return best usable item, or null when nothing can legitimately hit right now (do not swap, do not swing). */
    public static Choice choose(Situation s) {
        Pick best = null; double bestV = -1;
        for (Pick p : Pick.values()) {
            if (!usable(p, s)) continue;
            double v = expected(p, s);
            if (p == Pick.MACE && s.stunSlamWindow() && s.falling()) v += 4.0;   // finishing a stun slam beats a normal hit
            if (v > bestV) { bestV = v; best = p; }
        }
        if (best == null) return null;
        String why = best == Pick.MACE && s.stunSlamWindow() ? "stun slam follow-up"
                : best == Pick.MACE && s.falling() ? "mace smash"
                : best == Pick.MACE ? "breach swap (armor reduced)"
                : best == Pick.AXE && s.targetBlocking() ? "shield break"
                : "attribute swap to the item whose cooldown is ready";
        return new Choice(best, bestV, why);
    }
}

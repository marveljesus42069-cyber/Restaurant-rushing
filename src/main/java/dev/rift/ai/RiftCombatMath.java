package dev.rift.ai;

/**
 * Vanilla combat formulas as pure functions (no Minecraft types) so they can be unit tested.
 * These ESTIMATE what the game will compute; they never apply damage. Used for decisions only.
 */
public final class RiftCombatMath {
    private RiftCombatMath() {}

    public static final double CRYSTAL_POWER = 6.0, ANCHOR_POWER = 5.0;

    /** Vanilla explosion damage before armor: ((i^2 + i)/2) * 7 * power + 1, i = (1 - dist/(2*power)) * exposure. */
    public static double explosionRawDamage(double power, double distance, double exposure) {
        double radius = power * 2.0;
        if (distance >= radius) return 0.0;
        double impact = (1.0 - distance / radius) * Math.max(0.0, Math.min(1.0, exposure));
        return ((impact * impact + impact) / 2.0 * 7.0 * radius + 1.0);
    }

    /** Difficulty scaling for explosion damage in vanilla (players): peaceful 0, easy min(d/2+1,d), normal d, hard d*1.5. */
    public static double difficultyScale(double dmg, int difficulty) {
        return switch (difficulty) {
            case 0 -> 0.0;
            case 1 -> Math.min(dmg / 2.0 + 1.0, dmg);
            case 3 -> dmg * 1.5;
            default -> dmg;
        };
    }

    /** Armor + toughness reduction (CombatRules.getDamageAfterAbsorb). */
    public static double afterArmor(double dmg, double armor, double toughness) {
        double f = 2.0 + toughness / 4.0;
        double eff = Math.min(20.0, Math.max(armor / 5.0, armor - dmg / f));
        return dmg * (1.0 - eff / 25.0);
    }

    /** Enchantment protection: total EPF (capped at 20), each point removes 4%... i.e. dmg * (1 - EPF/25). */
    public static double afterEnchants(double dmg, int totalEpf) {
        return dmg * (1.0 - Math.min(20, Math.max(0, totalEpf)) / 25.0);
    }

    /** Resistance effect level (0 = none): 20% per level. */
    public static double afterResistance(double dmg, int level) { return dmg * Math.max(0.0, 1.0 - 0.2 * level); }

    /** Full estimate of damage one explosion deals to a defender; absorption is subtracted first by the caller. */
    public static double explosionDamage(double power, double distance, double exposure, int difficulty,
                                         double armor, double toughness, int epf, int resistanceLevel) {
        double d = difficultyScale(explosionRawDamage(power, distance, exposure), difficulty);
        d = afterArmor(d, armor, toughness);
        d = afterResistance(d, resistanceLevel);
        return afterEnchants(d, epf);
    }

    /** A totem saves the holder from lethal damage once; health+absorption is what a hit must beat. */
    public static boolean lethal(double health, double absorption, double dmg) { return dmg >= health + absorption; }

    /**
     * Trade evaluation for an explosion: positive means we gain (they lose more than we do).
     * hasTotem for each side lowers the weight of "lethal" because a pop costs the victim a resource, not the fight.
     */
    public static double tradeValue(double dmgToEnemy, double dmgToSelf, double enemyHealth, double selfHealth,
                                    boolean enemyHasTotem, boolean selfHasTotem) {
        double v = dmgToEnemy - dmgToSelf * 1.25;
        if (dmgToEnemy >= enemyHealth) v += enemyHasTotem ? 8.0 : 100.0;      // kill vs totem pop
        if (dmgToSelf >= selfHealth) v -= selfHasTotem ? 12.0 : 1000.0;       // never trade into our own death
        return v;
    }

    // ---- mace --------------------------------------------------------------------------------
    /** Vanilla gate: fall distance must exceed 1.5 and the attacker must not be elytra-gliding. */
    public static boolean maceSmashPossible(double fallDistance, boolean gliding, boolean onGround, boolean slowFalling, boolean inLiquidOrClimbing) {
        if (gliding || slowFalling || inLiquidOrClimbing || onGround) return false;   // fall distance is reset in these states
        return fallDistance > 1.5;
    }

    /** Smash bonus damage: 4/block for the first 3, 2/block for the next 5, 1/block after (plus density per block). */
    public static double maceBonusDamage(double fallDistance, int densityLevel) {
        if (fallDistance <= 1.5) return 0.0;
        double d = Math.min(fallDistance, 3.0) * 4.0;
        if (fallDistance > 3.0) d += (Math.min(fallDistance, 8.0) - 3.0) * 2.0;
        if (fallDistance > 8.0) d += (fallDistance - 8.0);
        return d + densityLevel * 0.5 * fallDistance;
    }

    /** Fall damage the attacker takes if the smash misses (vanilla: ceil(distance - 3), feather falling/armor ignored). */
    public static double fallDamageIfMiss(double fallDistance) { return Math.max(0.0, Math.ceil(fallDistance - 3.0)); }

    /** Fall distance accumulated by free-falling from peak to the target's head height (gravity only). */
    public static double fallDistanceAtTarget(double peakY, double targetHeadY) { return Math.max(0.0, peakY - targetHeadY); }

    /** Peak height reached by vertical velocity v0 (blocks/tick) under vanilla gravity 0.08 and drag 0.98. */
    public static double peakHeight(double v0) {
        double y = 0, v = v0;
        for (int i = 0; i < 400 && v > 0; i++) { y += v; v = (v - 0.08) * 0.98; }
        return y;
    }

    /** Ticks to fall a given distance from rest under vanilla gravity/drag. */
    public static int ticksToFall(double distance) {
        double y = 0, v = 0; int t = 0;
        while (y < distance && t < 1000) { v = (v - 0.08) * 0.98; y -= v; t++; }
        return t;
    }

    /** Is a smash worth it: expected bonus vs fall damage risk weighted by the miss probability. */
    public static double smashValue(double fallDistance, int density, double hitProbability, double selfHealth) {
        double gain = maceBonusDamage(fallDistance, density) * hitProbability;
        double risk = fallDamageIfMiss(fallDistance) * (1.0 - hitProbability);
        if (risk >= selfHealth) return -1000.0;
        return gain - risk * 1.5;
    }

    /** Vanilla bow power for a draw time in ticks (full power at 20), and the arrow gravity lift needed over a flight. */
    public static double bowPower(int drawTicks) {
        double f = drawTicks / 20.0; return Math.min(1.0, (f * f + f * 2.0) / 3.0);
    }
    public static double arrowGravityLift(double distance, double power) {
        double t = distance / Math.max(0.5, 3.0 * power); return 0.5 * 0.05 * t * t;
    }
}

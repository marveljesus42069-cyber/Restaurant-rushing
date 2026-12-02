package dev.rift.ai;

/**
 * Legitimacy gates (pure). The Minecraft side must route EVERY attack and every observation through these.
 * They only ever refuse; they never grant anything vanilla would not.
 */
public final class RiftFairness {
    private RiftFairness() {}
    public static final double ENTITY_REACH = 3.0, MAX_HEALTH = 20.0, BASE_ATTACK_DAMAGE = 1.0, VISION_RANGE = 64.0;

    /** Vanilla attack cooldown in ticks for an attack speed attribute value (20 / speed). */
    public static double cooldownTicks(double attackSpeed) { return 20.0 / attackSpeed; }

    /** Strength scale at a tick count after the last swing (0..1), as the player cooldown behaves (ignoring the 0.5 tick adjust). */
    public static double strength(double ticksSinceSwing, double attackSpeed) { return Math.max(0.0, Math.min(1.0, ticksSinceSwing / cooldownTicks(attackSpeed))); }

    /** Reach is measured eye-to-nearest-point of the target hitbox in vanilla; callers pass that distance. */
    public static boolean attackAllowed(double reachDistance, boolean lineOfSight, double strength, double minStrength, boolean holdsAttackItem) {
        return holdsAttackItem && lineOfSight && reachDistance <= ENTITY_REACH && strength >= minStrength;
    }

    /** Same gate with a weapon-specific reach (never below normal reach. */
    public static boolean attackAllowed(double reachDistance, boolean lineOfSight, double strength, double minStrength, boolean holdsAttackItem, double maxReach) {
        return holdsAttackItem && lineOfSight && reachDistance <= Math.max(ENTITY_REACH, maxReach) && strength >= minStrength;
    }

    /** Vanilla attack speed attribute of common weapons (items the bot uses); anything else is treated as a fist. */
    public static double attackSpeedOf(String weapon) {
        return switch (weapon) { case "sword" -> 1.6; case "axe" -> 1.0; case "mace" -> 0.6; default -> 4.0; };
    }

    /** Observation filter: the bot may only use enemy information it could see. Held items/armor visible; hidden inventory is not. */
    public static boolean canObserve(double distance, boolean lineOfSight, boolean infoIsHiddenInventory) {
        return !infoIsHiddenInventory && lineOfSight && distance <= VISION_RANGE;
    }

    public static boolean attributesAreVanilla(double maxHealth, double baseAttackDamage) {
        return Math.abs(maxHealth - MAX_HEALTH) < 1e-9 && Math.abs(baseAttackDamage - BASE_ATTACK_DAMAGE) < 1e-9;
    }

    /** Totems are an inventory fact: a replacement is only legitimate if the inventory really holds one. */
    public static boolean canUseItem(int countInInventory) { return countInInventory > 0; }

    // ---- damage plausibility (fake-damage guard) --------------------------------------------------------------------
    /** Vanilla base damage of the melee items RIFT carries (netherite tier) at full cooldown; anything else counts as a fist. */
    public static double baseDamageOf(String weapon) {
        return switch (weapon) { case "sword" -> 8.0; case "axe" -> 10.0; case "mace" -> 6.0; default -> BASE_ATTACK_DAMAGE; };
    }

    /**
     * Upper bound for one melee hit by vanilla rules: base damage scaled by cooldown strength ((0.2 + s^2 * 0.8)), Sharpness
     * (+0.5*level+0.5, scaled by strength), the x1.5 crit, and the mace smash bonus. A reported hit above this bound did not come from vanilla.
     */
    public static double maxMeleeDamage(String weapon, int sharpness, boolean crit, double strength, double maceBonus) {
        double s = Math.max(0.0, Math.min(1.0, strength));
        double base = baseDamageOf(weapon) * (0.2 + s * s * 0.8);
        double ench = sharpness > 0 ? (0.5 * sharpness + 0.5) * s : 0.0;
        double total = (base + ench) * (crit ? 1.5 : 1.0);
        return total + maceBonus;
    }

    /** Is a reported damage amount explainable by vanilla? (small float tolerance) */
    public static boolean damageIsVanilla(double reported, String weapon, int sharpness, boolean crit, double strength, double maceBonus) {
        return reported <= maxMeleeDamage(weapon, sharpness, crit, strength, maceBonus) + 1e-6;
    }
}

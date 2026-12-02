package dev.rift.ai;

/**
 * Follow-up planners between specialists (pure Java). Each only reads confirmed world results and answers
 * "what next, and is it worth it", never assuming that the previous step worked.
 */
public final class RiftFollowUp {
    private RiftFollowUp() {}

    public enum Next { SWORD, ANCHOR_SETUP, CRYSTAL_AGAIN, DENY_CRYSTAL, RETREAT, NONE }

    /** After a confirmed crystal hit (the explosion was reported by the world). */
    public static Next afterCrystal(boolean crystalHitConfirmed, double enemyHealthAfter, double ourHealth, boolean enemyKnockedIntoReach,
                                    double swordCharge, boolean haveCrystal, boolean haveObsidian, boolean haveAnchorAndGlowstone, boolean inNether) {
        if (!crystalHitConfirmed) return Next.NONE;
        if (ourHealth <= 6 && !haveCrystal) return Next.RETREAT;
        if (enemyKnockedIntoReach && swordCharge >= 0.9 && enemyHealthAfter <= 12) return Next.SWORD;   // finish with a vanilla sword hit
        if (haveAnchorAndGlowstone && !inNether && enemyHealthAfter > 8) return Next.ANCHOR_SETUP;       // crystal -> anchor setup
        if (haveCrystal && haveObsidian) return Next.CRYSTAL_AGAIN;
        return enemyKnockedIntoReach ? Next.SWORD : Next.NONE;
    }

    /** Predictive detonation: only when the enemy's predicted position at detonation time is inside the blast and ours is not lethal. */
    public static boolean shouldDetonateNow(double predictedEnemyDamage, double ourDamage, double ourHealthPlusAbsorption, double enemyHealthPlusAbsorption) {
        if (ourDamage >= ourHealthPlusAbsorption) return false;
        return predictedEnemyDamage >= Math.max(4.0, ourDamage * 1.5) || predictedEnemyDamage >= enemyHealthPlusAbsorption;
    }

    /** Crystal denial: break an enemy crystal near us when it would hurt us more than breaking it costs. */
    public static boolean shouldDenyEnemyCrystal(double damageToUsIfItBlows, double ourHealthPlusAbsorption, double distanceToCrystal, boolean ourSwingReady) {
        return ourSwingReady && distanceToCrystal <= 3.0 && damageToUsIfItBlows >= 3.0 && damageToUsIfItBlows < ourHealthPlusAbsorption + 8.0;
    }

    /** Obsidian protection: keep a block between us and a visible enemy crystal when no counter option exists. */
    public static boolean shouldProtectWithObsidian(boolean enemyCrystalVisibleNearUs, boolean haveObsidian, boolean canBreakItNow) {
        return enemyCrystalVisibleNearUs && haveObsidian && !canBreakItNow;
    }

    /** Mace follow-up decisions after a confirmed smash (counts as confirmed only when the world reports the hit). */
    public static Next afterMaceSmash(boolean smashConfirmed, double enemyHealthAfter, double swordCharge, boolean groundedNow) {
        if (!smashConfirmed) return Next.NONE;
        return groundedNow && swordCharge >= 0.9 && enemyHealthAfter > 0 ? Next.SWORD : Next.NONE;
    }
}

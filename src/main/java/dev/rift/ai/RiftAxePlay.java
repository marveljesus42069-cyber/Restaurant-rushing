package dev.rift.ai;

/**
 * AXE routines (pure Java): tells apart "hit a shield", "disabled a shield" and "hit an unshielded target" from what the
 * world reports, and plans bait -> punish and follow-ups. Nothing is assumed: classify() only reads before/after
 * observations of the victim (health, absorption, blocking, shield item cooldown).
 *
 * Vanilla facts used: an axe hit on a blocking player puts the shield on a cooldown (5 s = 100 ticks by default,
 * longer with Cleaving), and a blocked hit deals no health damage. The shield-cooldown number is read from the world,
 * so a different value on another build still classifies correctly.
 */
public final class RiftAxePlay {
    private RiftAxePlay() {}

    public enum Outcome { HIT_SHIELD, SHIELD_DISABLED, HIT_UNSHIELDED, NO_EFFECT }

    /** Observation of the victim right before our axe swing resolved and right after. */
    public record Obs(boolean blocking, double healthPlusAbsorption, int shieldCooldownTicks) {}

    public static Outcome classify(Obs before, Obs after, boolean ourHitRegistered) {
        if (!ourHitRegistered) return Outcome.NO_EFFECT;
        boolean disabled = after.shieldCooldownTicks() > 0 && before.shieldCooldownTicks() <= 0;
        boolean lostHealth = after.healthPlusAbsorption() < before.healthPlusAbsorption() - 1e-6;
        if (before.blocking() && disabled) return Outcome.SHIELD_DISABLED;
        if (before.blocking() && !lostHealth) return Outcome.HIT_SHIELD;
        if (lostHealth) return Outcome.HIT_UNSHIELDED;
        return Outcome.NO_EFFECT;
    }

    public enum Plan { BAIT_WAIT, AXE_PUNISH, AXE_CRIT, SPRINT_RESET, FOLLOW_SWORD, FOLLOW_MACE, HOLD }

    public record State(boolean enemyBlocking, boolean enemyShieldOnCooldown, int enemyShieldCooldownLeft,
                        double distance, double axeCharge, boolean falling, boolean sprinting,
                        boolean haveSword, boolean haveMace, double heightAboveEnemy,
                        Outcome lastOutcome, int ticksSinceLastOutcome,
                        boolean enemyWaitsForFirstHit) {}

    public record Decision(Plan plan, String reason) {}

    /** Bait -> punish -> follow-up. The stun-slam window itself is enforced elsewhere (RiftSwapPlanner / doHurtTarget). */
    public static Decision decide(State s) {
        // right after a disabled shield: the shield is down for a long time, use the best follow-up now
        if (s.lastOutcome() == Outcome.SHIELD_DISABLED && s.ticksSinceLastOutcome() <= 14) {
            if (s.haveMace() && s.falling() && s.heightAboveEnemy() >= 1.5)
                return new Decision(Plan.FOLLOW_MACE, "shield disabled while falling: mace smash (stun slam window)");
            if (s.haveSword()) return new Decision(Plan.FOLLOW_SWORD, "shield disabled: sword hits land until it recovers");
        }
        // blocked hit with no disable: stop feeding the shield, wait for the cooldown / gap
        if (s.lastOutcome() == Outcome.HIT_SHIELD && s.ticksSinceLastOutcome() <= 6 && s.enemyBlocking())
            return new Decision(Plan.BAIT_WAIT, "axe hit only a shield: back to rhythm, wait for the next swing window");
        if (s.enemyWaitsForFirstHit() && s.distance() < 4.5 && s.axeCharge() < 0.9)
            return new Decision(Plan.BAIT_WAIT, "opponent waits for us to commit");
        if (s.distance() > 3.0) return new Decision(Plan.HOLD, "out of reach");
        if (s.axeCharge() < 0.9) return new Decision(Plan.HOLD, "axe still charging");
        if (s.enemyBlocking() && !s.enemyShieldOnCooldown())
            return new Decision(Plan.AXE_PUNISH, "shield up: axe hit disables it");
        if (!s.enemyBlocking() && s.falling() && !s.sprinting())
            return new Decision(Plan.AXE_CRIT, "falling and not sprinting: vanilla crit");
        if (!s.sprinting()) return new Decision(Plan.SPRINT_RESET, "re-sprint before the next swing");
        return new Decision(Plan.AXE_PUNISH, "unshielded target in reach");
    }

    /** True when the opponent has just started holding an axe (trigger for axe-aware play). */
    public static boolean opponentSwitchedToAxe(boolean heldAxeBefore, boolean heldAxeNow) { return !heldAxeBefore && heldAxeNow; }

    /** Predictable-approach guard: true when the last N approach angles were all within `tol` degrees of each other. */
    public static boolean approachPredictable(double[] lastAnglesDeg, double tol) {
        if (lastAnglesDeg == null || lastAnglesDeg.length < 3) return false;
        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
        for (double a : lastAnglesDeg) { min = Math.min(min, a); max = Math.max(max, a); }
        return max - min <= tol;
    }
}

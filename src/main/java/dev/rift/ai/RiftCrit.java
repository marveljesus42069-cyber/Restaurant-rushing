package dev.rift.ai;

/**
 * Critical-hit and jump-reset decisions (pure Java, no Minecraft types).
 * Vanilla crit rule (Java Edition): attack charge > 0.9, falling (fallDistance > 0), not on ground, not climbing,
 * not in water, not blind, not riding, and NOT sprinting. The bot never gets a crit any other way.
 * Jump reset: jump on the tick a hit lands while on the ground. The real benefit is UNMEASURED; /rift lab must compare it.
 */
public final class RiftCrit {
    private RiftCrit() {}

    public static final int HURT_DURATION = 10;      // vanilla hurtTime starts here when damaged
    public static final double CRIT_MULTIPLIER = 1.5;
    public static final int JUMP_TICKS_TO_DESCENT = 7;   // ground jump: apex ~ tick 6, falling from ~7 (vanilla jump 0.42, gravity 0.08, drag 0.98)

    public record State(boolean onGround, double fallDistance, double velY, boolean sprinting, boolean inWater,
                        boolean climbing, boolean blind, boolean passenger, double attackCharge, int ticksToFullCharge,
                        boolean targetInReach, double reachToTarget, int hurtTime, boolean threatFromAbove) {}

    public enum Action { NONE, JUMP, DROP_SPRINT, ATTACK }
    public record Decision(Action action, String reason) {}

    /** The exact vanilla crit test. */
    public static boolean vanillaCrit(State s) {
        return s.attackCharge() > 0.9 && s.fallDistance() > 0.0 && !s.onGround() && !s.climbing()
                && !s.inWater() && !s.blind() && !s.passenger() && !s.sprinting();
    }

    /** Ticks until the attack cooldown reaches the 0.9 gate, matching RiftFairness.strength (ticksSinceSwing / (20 / attackSpeed)). */
    public static int ticksToFullCharge(double ticksSinceSwing, double attackSpeed) {
        double need = 0.9 * (20.0 / attackSpeed);
        return (int) Math.max(0, Math.ceil(need - ticksSinceSwing));
    }

    /** Damage with and without the crit multiplier (before armor). */
    public static double critDamage(double baseDamage) { return baseDamage * CRIT_MULTIPLIER; }

    /** Ticks the bot must wait after a ground jump before it is falling (so a crit is possible). */
    public static int ticksUntilFalling(double velY) {
        double v = velY; int t = 0;
        while (v > 0.0 && t < 40) { v = (v - 0.08) * 0.98; t++; }
        return t;
    }

    /**
     * One decision per tick, highest value first. Returns the single action to take this tick.
     * Never jumps into a mace-drop threat and never starts a crit jump while the next hit is not close to charged.
     */
    public static Decision decide(State s) {
        if (vanillaCrit(s) && s.targetInReach()) return new Decision(Action.ATTACK, "crit window open");
        // Airborne on the way to a crit: sprinting would cancel it, so drop sprint before the attack.
        if (!s.onGround() && s.sprinting() && s.attackCharge() > 0.6 && s.targetInReach()) return new Decision(Action.DROP_SPRINT, "sprint blocks crit");
        if (!s.onGround() && s.sprinting() && s.ticksToFullCharge() <= 2) return new Decision(Action.DROP_SPRINT, "prepare crit");
        if (s.onGround() && !s.threatFromAbove() && s.hurtTime() >= HURT_DURATION - 1) return new Decision(Action.JUMP, "jump reset on hit");
        // Start a crit jump so the descent lines up with a recovered cooldown and the target is within reach on the way down.
        if (s.onGround() && !s.threatFromAbove() && s.reachToTarget() < 4.2 && s.reachToTarget() > 1.2
                && s.ticksToFullCharge() <= JUMP_TICKS_TO_DESCENT + 1 && s.ticksToFullCharge() >= JUMP_TICKS_TO_DESCENT - 3)
            return new Decision(Action.JUMP, "crit jump timed to cooldown");
        return new Decision(Action.NONE, "");
    }
}

package dev.rift.ai;

/**
 * SWORD routines (pure Java): W-tap, S-tap, sprint reset, block-hit, jump crit, jump reset, combo preservation and
 * knockback-aware follow-up. Output is a set of real INPUT intents (forward/back/sprint/jump/attack/block, strafe sign);
 * the bot must apply them through its normal input path, never through velocity writes, and attacks still pass the
 * reach, line-of-sight and cooldown gates in doHurtTarget.
 *
 * ASSUMED, unverified in game: that a mob's attack/sprint interaction matches a player's for W-tap/sprint reset
 * (the vanilla sprint-knockback bonus is a player feature); the routines are timing intents, the world decides the result.
 * Block-hit needs a shield in the offhand; RIFT keeps a totem there while the reserve lasts, so it only runs when
 * the caller reports a shield is really held.
 */
public final class RiftSwordPlay {
    private RiftSwordPlay() {}

    public enum Move { NONE, W_TAP, S_TAP, SPRINT_RESET, BLOCK_HIT, JUMP_CRIT, JUMP_RESET, COMBO_PRESS, FOLLOW_UP, CLOSE_IN }

    public record State(
            double distance,             // eye to nearest point of the target hitbox
            double attackStrength,       // 0..1, the vanilla charge of the held item
            int ticksSinceOurHit,        // -1 when none recently
            int ticksSinceHurt,          // -1 when none recently
            boolean sprinting, boolean onGround, boolean falling,
            boolean enemyInHurtTime,     // enemy still has hurt-time (a combo is live)
            boolean enemyBlocking,
            boolean shieldHeld, boolean totemInOffhand,
            double expectedEnemyKnockbackBlocks, // how far our hit should push them (0 when unknown)
            int predictedEnemyStrafe) {}         // +1 / -1 / 0 from RiftOpponentProfile.predictedStrafe()

    public record Cmd(Move move, boolean forward, boolean back, boolean sprint, boolean jump, boolean attack,
                      boolean block, int strafe, String reason) {}

    public static final double REACH = 3.0, CRIT_JUMP_RANGE = 3.2, FULL_CHARGE = 0.9;

    private static Cmd c(Move m, boolean fwd, boolean back, boolean sprint, boolean jump, boolean atk, boolean block, int strafe, String why) {
        return new Cmd(m, fwd, back, sprint, jump, atk, block, strafe, why);
    }

    /** One decision per tick. Priority: react to being hit, keep a live combo, reset after our own hit, set up a crit, close in. */
    public static Cmd decide(State s) {
        int strafe = -s.predictedEnemyStrafe();    // lean against the predicted strafe so their path crosses our swing
        // 1. just hit: jump reset while grounded so the knockback lands on an airborne body (stays within vanilla jump rules)
        if (s.ticksSinceHurt() >= 0 && s.ticksSinceHurt() <= 1 && s.onGround())
            return c(Move.JUMP_RESET, true, false, false, true, false, false, strafe, "jump on the hit tick to cut horizontal knockback");

        // 2. combo preservation: enemy still in hurt-time and in reach -> stay on them, swing the moment charge is ready
        if (s.enemyInHurtTime() && s.distance() <= REACH && !s.enemyBlocking()) {
            boolean ready = s.attackStrength() >= FULL_CHARGE;
            return c(Move.COMBO_PRESS, true, false, true, false, ready, false, strafe, ready ? "combo: swing at full charge" : "combo: hold range until charged");
        }

        // 3. right after our own hit: W-tap / S-tap / sprint reset so the next hit gets a fresh sprint
        if (s.ticksSinceOurHit() >= 0 && s.ticksSinceOurHit() <= 2) {
            if (s.sprinting() && s.ticksSinceOurHit() == 0)
                return c(Move.W_TAP, false, false, false, false, false, false, strafe, "release forward for a tick, then re-sprint");
            if (!s.sprinting() && s.ticksSinceOurHit() <= 2 && s.onGround())
                return c(Move.SPRINT_RESET, true, false, true, false, false, false, strafe, "re-press sprint after the hit");
            if (s.enemyBlocking() && s.distance() < 2.0)
                return c(Move.S_TAP, false, true, false, false, false, false, strafe, "back off a step out of a blocking enemy's range");
        }

        // 4. block-hit: only with a shield really held (never while the totem occupies the offhand)
        if (s.shieldHeld() && !s.totemInOffhand() && s.attackStrength() < FULL_CHARGE && s.distance() <= REACH + 0.5)
            return c(Move.BLOCK_HIT, false, false, false, false, false, true, strafe, "raise the shield while the charge recovers");

        // 5. knockback-aware follow-up: the last hit pushed them out of reach -> sprint after them
        if (s.ticksSinceOurHit() >= 0 && s.ticksSinceOurHit() <= 8 && s.distance() > REACH
                && s.expectedEnemyKnockbackBlocks() > 0)
            return c(Move.FOLLOW_UP, true, false, true, false, false, false, strafe, "knocked out of reach: chase with sprint");

        // 6. jump crit: in range and charge will be ready by the time we fall
        if (s.onGround() && s.distance() <= CRIT_JUMP_RANGE && s.attackStrength() >= 0.6 && !s.enemyBlocking())
            return c(Move.JUMP_CRIT, true, false, false, true, false, false, strafe, "jump so the swing lands while falling (vanilla crit)");
        if (s.falling() && !s.sprinting() && s.attackStrength() >= FULL_CHARGE && s.distance() <= REACH)
            return c(Move.JUMP_CRIT, true, false, false, false, true, false, strafe, "falling, not sprinting, charged: swing (vanilla crit)");

        // 7. plain pressure
        if (s.distance() > REACH)
            return c(Move.CLOSE_IN, true, false, true, false, false, false, strafe, "close the distance");
        boolean ready = s.attackStrength() >= FULL_CHARGE && !s.enemyBlocking();
        return c(ready ? Move.COMBO_PRESS : Move.NONE, true, false, s.sprinting(), false, ready, false, strafe, ready ? "swing" : "wait for charge");
    }
}

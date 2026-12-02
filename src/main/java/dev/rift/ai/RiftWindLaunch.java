package dev.rift.ai;

/**
 * Self Wind Charge launch (pure Java): jump, throw the charge down at the feet near the top of the jump, confirm the burst
 * from what the world REPORTS (a sudden upward velocity gain), then measure the real launch height until landing.
 * Nothing here moves the player or spawns anything. A failed burst is recorded as a failure, never assumed a success.
 * The player-use cooldown of a Wind Charge is 10 ticks; MIN_USE_GAP enforces it and the bot's own cooldown is longer.
 */
public final class RiftWindLaunch {
    public enum Phase { IDLE, JUMP, THROW, CONFIRM, TRACK }
    public enum Order { NONE, JUMP, THROW }

    /** What the world says this tick. */
    public record Report(boolean onGround, double y, double vy, double prevVy) {}

    public static final int MIN_USE_GAP = 10, JUMP_TIMEOUT = 8, CONFIRM_TICKS = 4, TRACK_TIMEOUT = 120, COOLDOWN_OK = 40, COOLDOWN_FAIL = 60;
    public static final double MIN_RISE = 0.45;          // do not throw before the jump has really lifted us
    public static final double APEX_VY = 0.12;           // throw at/after the top of the jump
    public static final double BURST_VY_GAIN = 0.5;      // an upward gain this large in one tick is the wind burst

    private Phase phase = Phase.IDLE;
    private int ticks, cooldown, sinceThrow = 1000;
    private double startY, peakY;
    public int attempts, bursts, failures;
    public double lastHeight, bestHeight, totalHeight;

    public Phase phase() { return phase; }
    public boolean active() { return phase != Phase.IDLE; }
    public void tickCooldown() { if (cooldown > 0) cooldown--; sinceThrow++; }
    public boolean ready() { return phase == Phase.IDLE && cooldown <= 0 && sinceThrow >= MIN_USE_GAP; }
    public double averageHeight() { return bursts == 0 ? 0.0 : totalHeight / bursts; }

    public void begin(double y) { phase = Phase.JUMP; ticks = 0; startY = y; peakY = y; attempts++; }
    public void abort() { if (phase != Phase.IDLE) { failures++; finish(COOLDOWN_FAIL); } }

    public Order tick(Report r) {
        if (phase == Phase.IDLE) return Order.NONE;
        ticks++;
        peakY = Math.max(peakY, r.y());
        switch (phase) {
            case JUMP -> {
                if (ticks > JUMP_TIMEOUT && r.onGround()) { failures++; finish(COOLDOWN_FAIL); return Order.NONE; }
                if (r.onGround() && ticks == 1) return Order.JUMP;
                if (!r.onGround() && r.y() - startY >= MIN_RISE && r.vy() <= APEX_VY) { phase = Phase.THROW; ticks = 0; return tick(r); }
                if (ticks > JUMP_TIMEOUT * 2) { failures++; finish(COOLDOWN_FAIL); }
                return Order.NONE;
            }
            case THROW -> {
                if (sinceThrow < MIN_USE_GAP) return Order.NONE;   // never bypass the use cooldown
                sinceThrow = 0; phase = Phase.CONFIRM; ticks = 0;
                return Order.THROW;
            }
            case CONFIRM -> {
                if (r.vy() - r.prevVy() >= BURST_VY_GAIN) { bursts++; phase = Phase.TRACK; ticks = 0; return Order.NONE; }
                if (ticks > CONFIRM_TICKS) { failures++; finish(COOLDOWN_FAIL); }
                return Order.NONE;
            }
            case TRACK -> {
                if ((r.onGround() && ticks > 2) || ticks > TRACK_TIMEOUT) {
                    lastHeight = peakY - startY; bestHeight = Math.max(bestHeight, lastHeight); totalHeight += lastHeight;
                    finish(COOLDOWN_OK);
                }
                return Order.NONE;
            }
            default -> { return Order.NONE; }
        }
    }

    private void finish(int cd) { phase = Phase.IDLE; ticks = 0; cooldown = cd; }
}

package dev.legion;

/**
 * Commander mace attack (pure). Uses only what a player can do: a wind charge thrown at his own feet to gain height, then falling onto the target
 * with an UNENCHANTED mace. The smash damage comes from the vanilla mace and fall distance, nothing is added here.
 */
public final class LegionMace {
    public enum Phase { IDLE, RISE, DIVE, RECOVER }
    public enum Act { NONE, THROW_CHARGE, STEER_TO_TARGET }
    public record In(boolean hasTarget, boolean onGround, double flatDist, double vy, double fallDistance, boolean lineOfSight, double healthFrac) {}

    public static final double MIN_START = 3.0, MAX_START = 9.0, MIN_HEALTH = 0.4;
    public static final int RISE_LIMIT = 40, DIVE_LIMIT = 60, COOLDOWN = 200;

    private Phase phase = Phase.IDLE;
    private int ticks, cooldown, charges;
    public int dives, throwsDone;

    public LegionMace(int charges) { this.charges = charges; }
    public Phase phase() { return phase; }
    public int charges() { return charges; }
    public boolean active() { return phase != Phase.IDLE; }

    /** Call every tick the goal runs. */
    public Act step(In in) {
        if (cooldown > 0) cooldown--;
        switch (phase) {
            case IDLE -> {
                if (cooldown == 0 && charges > 0 && in.hasTarget() && in.onGround() && in.lineOfSight()
                        && in.flatDist() >= MIN_START && in.flatDist() <= MAX_START && in.healthFrac() >= MIN_HEALTH) {
                    charges--; throwsDone++; phase = Phase.RISE; ticks = 0; return Act.THROW_CHARGE;
                }
                return Act.NONE;
            }
            case RISE -> {
                ticks++;
                if (!in.hasTarget() || ticks > RISE_LIMIT) { finish(); return Act.NONE; }
                if (ticks > 2 && in.vy() <= 0.0) { phase = Phase.DIVE; ticks = 0; dives++; return Act.STEER_TO_TARGET; }
                return Act.STEER_TO_TARGET;      // limited air control while rising
            }
            case DIVE -> {
                ticks++;
                if (!in.hasTarget() || ticks > DIVE_LIMIT || (in.onGround() && ticks > 2)) { finish(); return Act.NONE; }
                return Act.STEER_TO_TARGET;
            }
            default -> { if (--ticks <= 0) phase = Phase.IDLE; return Act.NONE; }
        }
    }

    private void finish() { phase = Phase.RECOVER; ticks = 10; cooldown = COOLDOWN; }
}

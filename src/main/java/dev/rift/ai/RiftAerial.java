package dev.rift.ai;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java brains for RIFT's aerial game: the elytra-mace dive and thrown pearls.
 * No Minecraft classes, so the numbers can be tested outside the game. The bot feeds
 * Input every tick and applies Output; every effect on the world (wind charge, elytra
 * flag, swing) is done by the bot with real game mechanics, never faked here.
 *
 * Elytra-mace in one line: wind-charge up, glide over the target, dive, drop the
 * elytra (a mace smash does not count while gliding), smash. Fall distance is capped
 * while gliding shallowly and builds again once the dive is steep, so the planner
 * dives instead of gliding flat into the target.
 */
public final class RiftAerial {
    public enum Phase { IDLE, LAUNCH, CLIMB, GLIDE, FALL, STRIKE, RECOVER }

    public record Input(double sx, double sy, double sz, double svx, double svy, double svz,
                        double ex, double ey, double ez, double evx, double evy, double evz,
                        boolean onGround, boolean enemyBlocking, double fallDistance,
                        boolean headroom, boolean launchReady) {}

    public static final class Output {
        public Phase phase = Phase.IDLE;
        public double yaw, pitch;            // Minecraft convention: pitch > 0 looks down
        public boolean deployElytra, retractElytra, throwWindCharge, wantMace, attack;
        public boolean launchForward;        // bot gives a sprint-sized push toward the enemy on LAUNCH
        public boolean steer;                // bot may nudge horizontal velocity toward (steerX, steerZ)
        public double steerX, steerZ;
    }

    // ---- tuning ----
    public static final double MIN_START_RANGE = 6.0, MAX_START_RANGE = 16.0;
    public static final double STEER_ACCEL = 0.04, DROP_RANGE = 4.5, MIN_DROP_HEIGHT = 5.5, STRIKE_RANGE = 3.4, MIN_SMASH_FALL = 2.0;
    public static final int GLIDE_TIMEOUT = 90, FALL_TIMEOUT = 60, STRIKE_TICKS = 2, RECOVER_TICKS = 6;

    public static final int MAX_CHAIN = 3, CHAIN_COOLDOWN = 20, NORMAL_COOLDOWN = 100;
    public static final double CHAIN_MIN_HEALTH = 14.0;

    private Phase phase = Phase.IDLE;
    private int ticks, cooldown;
    private boolean smashConfirmed, chainSafe;
    private double selfHealth = 20.0;
    public int chain, smashes, missedSmashes, abortedUnsafe;

    /** Bot reports the REAL result of the smash attack (doHurtTarget returned true). A miss is never counted as a hit. */
    public void confirmSmash(boolean hit) { if (hit) { smashConfirmed = true; smashes++; } else missedSmashes++; }
    /** Bot says whether a follow-up is safe right now (health, wind charge left, room above). */
    public void setChainSafe(boolean safe, double selfHealthNow) { chainSafe = safe; selfHealth = selfHealthNow; }

    public Phase phase() { return phase; }
    public boolean active() { return phase != Phase.IDLE && phase != Phase.RECOVER; }
    public void abort(int cd) { phase = Phase.RECOVER; ticks = 0; cooldown = Math.max(cooldown, cd); }
    public void reset() { phase = Phase.IDLE; ticks = 0; }

    public Output step(Input in) {
        Output out = new Output();
        if (cooldown > 0) cooldown--;
        double drop = in.sy() - in.ey();
        // Lead the target by roughly the time a free fall from this height takes.
        double lead = drop > 0 ? clamp(0.9 * Math.sqrt(2.0 * drop / 0.08), 6.0, 18.0) : 6.0;
        double dx = in.ex() + in.evx() * lead - in.sx(), dz = in.ez() + in.evz() * lead - in.sz();
        double hd = Math.sqrt(dx * dx + dz * dz);
        double dist3 = Math.sqrt(hd * hd + drop * drop);
        out.yaw = Math.toDegrees(Math.atan2(dz, dx)) - 90.0;
        ticks++;

        switch (phase) {
            case IDLE -> {
                if (cooldown > 0 || in.enemyBlocking() || hd < MIN_START_RANGE || hd > MAX_START_RANGE) break;
                if (in.onGround() && in.headroom() && in.launchReady()) {
                    phase = Phase.LAUNCH; ticks = 0;
                    out.throwWindCharge = true; out.launchForward = true; out.pitch = 90.0;
                } else if (!in.onGround() && drop >= MIN_DROP_HEIGHT && in.svy() <= 0.3) {
                    phase = Phase.GLIDE; ticks = 0;
                }
            }
            case LAUNCH -> {
                out.pitch = 90.0;
                if (in.svy() > 0.4) { phase = Phase.CLIMB; ticks = 0; }
                else if (ticks > 8) abort(60);
            }
            case CLIMB -> {
                out.pitch = -20.0; out.steer = true;
                if (in.svy() <= 0.12 || ticks > 30) {
                    if (drop < 4.0) abort(60);
                    else { phase = Phase.GLIDE; ticks = 0; }
                }
            }
            case GLIDE -> {
                out.deployElytra = true; out.steer = true;
                double speed = Math.sqrt(in.svx() * in.svx() + in.svz() * in.svz());
                double desired = Math.toDegrees(Math.atan2(Math.max(0.0, drop - 6.0), Math.max(1.0, hd)));
                if (speed < 0.45) desired += 10.0;      // keep flying speed: a stalled elytra just drops
                out.pitch = clamp(desired, -10.0, 40.0);
                if (in.onGround() && ticks > 5) { abort(80); break; }
                if (drop < 4.0 && hd > DROP_RANGE) { abort(80); break; }
                if (ticks > GLIDE_TIMEOUT) { abort(100); break; }
                if (hd <= DROP_RANGE && drop >= MIN_DROP_HEIGHT) {
                    phase = Phase.FALL; ticks = 0;        // drop the elytra over him, fall distance builds from here
                    out.retractElytra = true; out.wantMace = true; out.steer = true; out.pitch = 60.0;
                }
            }
            case FALL -> {
                out.retractElytra = true; out.wantMace = true; out.steer = true; out.pitch = 60.0;
                if (in.onGround() || ticks > FALL_TIMEOUT) { abort(100); break; }
                // Never commit to a smash that cannot pay for its own fall damage if it misses (vanilla fall damage, 60% hit guess).
                if (hd > STRIKE_RANGE && RiftCombatMath.smashValue(in.fallDistance() + Math.max(0.0, drop), 0, 0.6, selfHealth) < 0) {
                    abortedUnsafe++; abort(100); break;
                }
                if (dist3 <= STRIKE_RANGE && in.fallDistance() >= MIN_SMASH_FALL) {
                    phase = Phase.STRIKE; ticks = 0;
                    out.attack = true;
                }
            }
            case STRIKE -> {
                out.retractElytra = true; out.wantMace = true; out.attack = true; out.pitch = 60.0;
                if (ticks >= STRIKE_TICKS) {
                    // Chain only after a CONFIRMED hit, while it is safe, and never more than MAX_CHAIN in a row.
                    boolean again = smashConfirmed && chainSafe && selfHealth >= CHAIN_MIN_HEALTH && chain < MAX_CHAIN;
                    chain = again ? chain + 1 : 0;
                    smashConfirmed = false;
                    phase = Phase.RECOVER; ticks = 0;
                    cooldown = Math.max(cooldown, again ? CHAIN_COOLDOWN : NORMAL_COOLDOWN);
                }
            }
            case RECOVER -> {
                out.retractElytra = true;
                if (ticks >= RECOVER_TICKS || in.onGround()) { phase = Phase.IDLE; ticks = 0; }
            }
        }
        out.phase = phase;
        if (out.steer) { out.steerX = dx; out.steerZ = dz; }
        return out;
    }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    // ======================= Thrown pearls =======================

    public static final class Pearl {
        public static final double GRAVITY = 0.03, DRAG = 0.99, SPEED = 1.5;
        public record Throw(double yaw, double pitch, double miss, int ticks) {}

        /** Test whether a point is inside a solid block (supplied by the bot). */
        public interface Solid { boolean at(double x, double y, double z); }

        /** Sweep the throw pitch; return the throw whose flight passes closest to the target. */
        public static Throw solve(double fx, double fy, double fz, double tx, double ty, double tz) {
            double yaw = Math.toDegrees(Math.atan2(tz - fz, tx - fx)) - 90.0;
            double hx = -Math.sin(Math.toRadians(yaw)), hz = Math.cos(Math.toRadians(yaw));
            Throw best = null;
            for (double pitch = -80.0; pitch <= 60.0; pitch += 0.25) {
                double c = Math.cos(Math.toRadians(pitch)), s = -Math.sin(Math.toRadians(pitch));
                double vx = hx * c * SPEED, vy = s * SPEED, vz = hz * c * SPEED;
                double x = fx, y = fy, z = fz, miss = Double.MAX_VALUE;
                int at = 0;
                for (int t = 1; t <= 160; t++) {
                    x += vx; y += vy; z += vz;
                    vx *= DRAG; vy = vy * DRAG - GRAVITY; vz *= DRAG;
                    double d = Math.sqrt((x - tx) * (x - tx) + (y - ty) * (y - ty) + (z - tz) * (z - tz));
                    if (d < miss) { miss = d; at = t; }
                    if (y < ty - 8.0 && vy < 0) break;
                }
                if (best == null || miss + at * 0.01 < best.miss() + best.ticks() * 0.01) best = new Throw(yaw, pitch, miss, at);
            }
            return best;
        }

        /** Flight path of a throw, for the bot's line-of-flight block check. */
        public static List<double[]> trajectory(double fx, double fy, double fz,
                                                double yaw, double pitch, int maxTicks) {
            List<double[]> pts = new ArrayList<>();
            double hx = -Math.sin(Math.toRadians(yaw)), hz = Math.cos(Math.toRadians(yaw));
            double c = Math.cos(Math.toRadians(pitch)), s = -Math.sin(Math.toRadians(pitch));
            double vx = hx * c * SPEED, vy = s * SPEED, vz = hz * c * SPEED, x = fx, y = fy, z = fz;
            for (int t = 0; t < maxTicks; t++) {
                x += vx; y += vy; z += vz;
                vx *= DRAG; vy = vy * DRAG - GRAVITY; vz *= DRAG;
                pts.add(new double[]{x, y, z});
            }
            return pts;
        }

        /** Where a pearl already in flight will land: {x, y, z, ticks}, or null if it never does. */
        public static double[] landing(double px, double py, double pz,
                                       double vx, double vy, double vz, Solid solid, int maxTicks) {
            double x = px, y = py, z = pz;
            for (int t = 1; t <= maxTicks; t++) {
                double nx = x + vx, ny = y + vy, nz = z + vz;
                if (solid.at(nx, ny, nz)) return new double[]{x, y, z, t};
                x = nx; y = ny; z = nz;
                vx *= DRAG; vy = vy * DRAG - GRAVITY; vz *= DRAG;
                if (y < -70) return null;
            }
            return null;
        }
    }

    // ======================= Pearl catch =======================

    public enum CatchPlan { IGNORE, INTERCEPT, AMBUSH }

    /**
     * An enemy pearl is coming. If it lands on top of us, catch it before it lands (we
     * keep the pearl and the thrower does not get his teleport). If it lands nearby,
     * pre-position at the landing point and hit him the moment he arrives.
     */
    public static CatchPlan catchPlan(double selfX, double selfZ, double landX, double landZ) {
        double d = Math.sqrt((landX - selfX) * (landX - selfX) + (landZ - selfZ) * (landZ - selfZ));
        if (d <= 2.5) return CatchPlan.INTERCEPT;
        if (d <= 14.0) return CatchPlan.AMBUSH;
        return CatchPlan.IGNORE;
    }
}

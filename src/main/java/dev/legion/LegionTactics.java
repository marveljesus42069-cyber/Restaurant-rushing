package dev.legion;

import dev.legion.Roster.SoldierClass;
import java.util.*;

/**
 * Pure Legion tactics: duties, positioning orders, retreat/regroup, commander target assignment and anti-RIFT behaviour.
 * It only ever picks WHERE to go and WHETHER to commit. Damage, reach and cooldowns stay vanilla (the entity attacks through MeleeAttackGoal).
 * Inputs are things any player could see (position, facing, health bar, held item); nothing here reads hidden state.
 */
public final class LegionTactics {
    private LegionTactics() {}

    public enum Duty { VANGUARD, ASSASSIN, ARCHER, TANK, CRYSTAL, ANCHOR, SUPPORT, COMMANDER }
    public enum Mode { ATTACK, RING, FLANK, RETREAT, REGROUP, RUSH }
    public record Order(Mode mode, double x, double z) {}
    /** What can be observed about the enemy. */
    public record Enemy(int id, double x, double z, double yawDeg, double healthFrac, boolean holdsExplosive, boolean recoveringFromAerial, boolean dangerous) {}

    public static final double RETREAT_BELOW = 0.35, RESUME_ABOVE = 0.70, GOLDEN = 137.50776405;

    public static Duty duty(SoldierClass cls, boolean commander, int id) {
        if (commander) return Duty.COMMANDER;
        return switch (cls) {
            case INFANTRY -> id % 5 == 0 ? Duty.SUPPORT : Duty.VANGUARD;
            case BREAKER, LANCER -> Duty.ASSASSIN;
            case MARKSMAN -> Duty.ARCHER;
            case CRUSHER -> Duty.TANK;
            case DEMOLITION -> id % 2 == 0 ? Duty.CRYSTAL : Duty.ANCHOR;
        };
    }

    /** Preferred distance from the enemy. Explosive threats push everyone outwards so one blast cannot hit several soldiers. */
    public static double ringRadius(Duty d, boolean enemyHoldsExplosive) {
        double base = switch (d) {
            case VANGUARD -> 2.4; case TANK -> 2.8; case ASSASSIN -> 2.2; case COMMANDER -> 7.0;
            case SUPPORT -> 6.0; case ARCHER -> 12.0; case CRYSTAL, ANCHOR -> 8.0;
        };
        return enemyHoldsExplosive && base < 6.0 ? base + 1.8 : base;
    }

    /** Evenly scattered bearing per soldier (golden angle) so pressure comes from many directions at once. */
    public static double slotAngleDeg(int soldierId) { return (soldierId * GOLDEN) % 360.0; }

    public static boolean shouldRetreat(double health, boolean alreadyRetreating) {
        return alreadyRetreating ? health < RESUME_ABOVE : health < RETREAT_BELOW;
    }

    public static Order order(Duty d, int id, double sx, double sz, Enemy e, double health, boolean retreating, double rallyX, double rallyZ) {
        double dx = sx - e.x(), dz = sz - e.z(), dist = Math.hypot(dx, dz);
        if (shouldRetreat(health, retreating)) {
            if (dist < 14.0) { double nx = dist < 1e-6 ? 1 : dx / dist, nz = dist < 1e-6 ? 0 : dz / dist;
                return new Order(Mode.RETREAT, e.x() + nx * 16.0, e.z() + nz * 16.0); }
            return new Order(Mode.REGROUP, rallyX, rallyZ);
        }
        double r = ringRadius(d, e.holdsExplosive());
        boolean melee = d == Duty.VANGUARD || d == Duty.TANK || d == Duty.ASSASSIN;
        // Interrupt setups: an explosive in hand or a failed aerial attack means the melee soldiers commit right now, from their own bearing.
        boolean rush = melee && (e.holdsExplosive() || e.recoveringFromAerial());
        double ang = Math.toRadians(slotAngleDeg(id));
        if (d == Duty.ASSASSIN) ang = Math.toRadians(e.yawDeg() + 90.0 + 180.0 + (id % 2 == 0 ? 25 : -25));   // behind the enemy: MC yaw 0 faces +z, so +z-facing back is -z
        // Tanks hold the side the enemy faces so weaker allies are shielded.
        if (d == Duty.TANK) ang = Math.toRadians(e.yawDeg() + 90.0 + (id % 2 == 0 ? 20 : -20));
        double tx = e.x() + Math.cos(ang) * r, tz = e.z() + Math.sin(ang) * r;
        if (melee && dist <= r + 1.2) return new Order(rush ? Mode.RUSH : Mode.ATTACK, e.x(), e.z());
        if (melee && (rush)) return new Order(Mode.RUSH, e.x(), e.z());
        return new Order(d == Duty.ASSASSIN ? Mode.FLANK : Mode.RING, tx, tz);
    }

    /** Focus fire: weakest and most dangerous first, but never more than ~60 percent of the force on one enemy when several exist. */
    public static Map<Integer, Integer> assignTargets(List<Enemy> enemies, List<Integer> soldierIds, double cx, double cz) {
        Map<Integer, Integer> out = new LinkedHashMap<>();
        if (enemies.isEmpty()) return out;
        List<Enemy> ranked = new ArrayList<>(enemies);
        ranked.sort(Comparator.comparingDouble((Enemy e) -> -(2.0 * (1.0 - e.healthFrac()) + (e.dangerous() ? 1.0 : 0.0) - Math.hypot(e.x() - cx, e.z() - cz) / 50.0)));
        int n = soldierIds.size();
        int cap = ranked.size() == 1 ? n : (int) Math.ceil(n * 0.6);
        int i = 0;
        for (Enemy e : ranked) {
            int take = (e == ranked.get(ranked.size() - 1)) ? n - i : Math.min(cap, n - i);
            for (int k = 0; k < take; k++) out.put(soldierIds.get(i++), e.id());
            if (i >= n) break;
        }
        return out;
    }

    /** Spot 2.5 blocks behind an injured ally, on the side away from the enemy, so the support shields without standing in front. */
    public static double[] supportSpot(double allyX, double allyZ, double enemyX, double enemyZ) {
        double dx = allyX - enemyX, dz = allyZ - enemyZ, d = Math.hypot(dx, dz);
        if (d < 1e-6) return new double[]{allyX + 2.5, allyZ};
        return new double[]{allyX + dx / d * 2.5, allyZ + dz / d * 2.5};
    }

    /** True when the soldier stands behind the enemy (enemy facing away from him). MC yaw 0 faces +z, so facing = (-sin yaw, cos yaw). */
    public static boolean isBehind(Enemy e, double sx, double sz) {
        double dx = sx - e.x(), dz = sz - e.z(), d = Math.hypot(dx, dz);
        if (d < 1e-6) return false;
        double yaw = Math.toRadians(e.yawDeg()), fx = -Math.sin(yaw), fz = Math.cos(yaw);
        return (dx / d) * fx + (dz / d) * fz < -0.3;
    }

    /**
     * Attacking RIFT one at a time is dangerous. Assassins hold their flank point until two allies are already on him or they are behind him,
     * so they strike together. Vanguards and tanks start the fight; rushes (explosive in hand, failed dive) are never held back.
     */
    public static Order coordinate(Duty d, Order o, Enemy e, double sx, double sz, int alliesOnEnemy) {
        if (d != Duty.ASSASSIN || o.mode() != Mode.ATTACK) return o;
        if (alliesOnEnemy >= 2 || isBehind(e, sx, sz)) return o;
        double yaw = Math.toRadians(e.yawDeg());
        double r = 4.5;     // wait just outside his reach, behind him
        return new Order(Mode.FLANK, e.x() + Math.sin(yaw) * r, e.z() - Math.cos(yaw) * r);
    }
}

package dev.rift.ai;

import java.util.*;

/**
 * Threat ledger (pure). Collects every hazard RIFT can LEGITIMATELY observe (crystals, charged anchors, TNT minecarts, mace
 * carriers, projectiles, falls, melee) with the damage vanilla would deal to RIFT's own armor and the server tick it lands.
 * It then answers the auto-totem questions: how much is coming, is it lethal without a totem, how many pops will it cost.
 *
 * Fairness: a hazard flagged as not observable (behind a wall, outside vision, hidden inventory) is REJECTED and counted.
 * Vanilla damage immunity is modelled: a second hit within 10 ticks of the first only deals the amount above it.
 */
public final class RiftThreatLedger {
    public enum Kind { CRYSTAL, ANCHOR, TNT_CART, TNT, MACE, PROJECTILE, FALL, MELEE, OTHER }
    /** damage = already armor/enchant reduced, as vanilla would apply it to RIFT. etaTick = absolute server tick of impact. */
    public record Hazard(String key, Kind kind, double damage, long etaTick, boolean observable) {}
    /** RIFT's own protection, read from the real entity (never assumed better than it is). */
    public record Mitigation(int difficulty, double armor, double toughness, int epf, int resistance) {}

    public static final int IMMUNITY_TICKS = 10;

    private final Map<String, Hazard> map = new LinkedHashMap<>();
    public int rejectedHidden;

    /** Insert or replace by key. Returns false (and counts it) if the hazard could not have been observed. */
    public boolean put(Hazard h) {
        if (!h.observable()) { rejectedHidden++; return false; }
        map.put(h.key(), h); return true;
    }
    public void remove(String key) { map.remove(key); }
    public void clear() { map.clear(); }
    public int size() { return map.size(); }

    /** Drop hazards whose impact tick has passed (they either hit, which the world reports, or missed). */
    public void expire(long nowTick) { map.values().removeIf(h -> h.etaTick() < nowTick); }

    public List<Hazard> within(long nowTick, int horizonTicks) {
        List<Hazard> l = new ArrayList<>();
        for (Hazard h : map.values()) if (h.etaTick() >= nowTick && h.etaTick() <= nowTick + horizonTicks) l.add(h);
        l.sort(Comparator.comparingLong(Hazard::etaTick));
        return l;
    }

    /** Damage list after vanilla damage immunity, in impact order. */
    public double[] appliedDamages(long nowTick, int horizonTicks) {
        List<Hazard> l = within(nowTick, horizonTicks);
        double[] d = new double[l.size()]; long[] t = new long[l.size()];
        for (int i = 0; i < d.length; i++) { d[i] = l.get(i).damage(); t[i] = l.get(i).etaTick(); }
        return applyImmunity(d, t);
    }

    public double predictedTotal(long nowTick, int horizonTicks) { double s = 0; for (double d : appliedDamages(nowTick, horizonTicks)) s += d; return s; }

    /** Server tick of the first hazard that would be lethal without any totem, or Long.MAX_VALUE. */
    public long firstLethalTick(double health, double absorption, long nowTick, int horizonTicks) {
        List<Hazard> l = within(nowTick, horizonTicks);
        double[] d = new double[l.size()]; long[] t = new long[l.size()];
        for (int i = 0; i < d.length; i++) { d[i] = l.get(i).damage(); t[i] = l.get(i).etaTick(); }
        double[] applied = applyImmunity(d, t); double left = health + absorption;
        for (int i = 0; i < applied.length; i++) { left -= applied[i]; if (left <= 0) return t[i]; }
        return Long.MAX_VALUE;
    }

    public boolean lethalWithoutTotem(double health, double absorption, long nowTick, int horizonTicks) {
        return firstLethalTick(health, absorption, nowTick, horizonTicks) != Long.MAX_VALUE;
    }

    /** Pops the incoming hazards will cost, and whether RIFT dies even with this many totems. {pops, died}. */
    public int[] outcome(double health, double absorption, int totems, long nowTick, int horizonTicks) {
        return RiftTotemController.simulateSequence(appliedDamages(nowTick, horizonTicks), health, absorption, totems);
    }

    /**
     * Vanilla immunity: damage within IMMUNITY_TICKS of the last applied hit only counts for the part above that hit;
     * a hit at least IMMUNITY_TICKS later applies in full and opens a new window.
     */
    public static double[] applyImmunity(double[] dmg, long[] eta) {
        double[] out = new double[dmg.length];
        long windowStart = Long.MIN_VALUE; double last = 0;
        for (int i = 0; i < dmg.length; i++) {
            if (windowStart == Long.MIN_VALUE || eta[i] - windowStart >= IMMUNITY_TICKS) { out[i] = dmg[i]; windowStart = eta[i]; last = dmg[i]; }
            else if (dmg[i] > last) { out[i] = dmg[i] - last; last = dmg[i]; }
            else out[i] = 0;
        }
        return out;
    }

    // ---- hazard builders: vanilla numbers, RIFT's own mitigation ---------------------------------------------------
    public static Hazard explosion(String key, Kind kind, double power, double distance, double exposure, long etaTick, Mitigation m, boolean observable) {
        double d = RiftCombatMath.explosionDamage(power, distance, exposure, m.difficulty(), m.armor(), m.toughness(), m.epf(), m.resistance());
        return new Hazard(key, kind, d, etaTick, observable);
    }
    /** Mace: base 6 + vanilla smash bonus for the fall distance, reduced by armor and enchantments. */
    public static Hazard mace(String key, double fallDistance, int density, long etaTick, Mitigation m, boolean observable) {
        double raw = 6.0 + RiftCombatMath.maceBonusDamage(fallDistance, density);
        double d = RiftCombatMath.afterEnchants(RiftCombatMath.afterResistance(RiftCombatMath.afterArmor(raw, m.armor(), m.toughness()), m.resistance()), m.epf());
        return new Hazard(key, Kind.MACE, d, etaTick, observable);
    }
    public static Hazard projectile(String key, double rawDamage, long etaTick, Mitigation m, boolean observable) {
        double d = RiftCombatMath.afterEnchants(RiftCombatMath.afterResistance(RiftCombatMath.afterArmor(rawDamage, m.armor(), m.toughness()), m.resistance()), m.epf());
        return new Hazard(key, Kind.PROJECTILE, d, etaTick, observable);
    }
    public static Hazard fall(String key, double fallDistance, long etaTick) {
        return new Hazard(key, Kind.FALL, RiftCombatMath.fallDamageIfMiss(fallDistance), etaTick, true);   // vanilla fall damage ignores armor
    }
}

package dev.rift.ai;

import java.util.*;

/**
 * Central AUTO brain (pure Java, no Minecraft types).
 *
 * Ranks the five specialists (sword, axe, mace, crystal, cart) from three things:
 *   1. the situational score from RiftTactics (this decides AVAILABILITY: a specialist scoring <= 0 is never picked),
 *   2. counters to the opponent's observed style (shield -> axe, airborne -> mace, ...),
 *   3. MEASURED performance of each specialist against this opponent (shrunk toward 0 until there is data).
 * The pick is held with hysteresis (minimum hold time and a clear margin), so AUTO does not flip between specialists.
 * Anchor scoring is folded into the crystal family; "wait_bait" is not a specialist and is exposed separately.
 *
 * Nothing here touches the world: the caller reports what the world showed (FightReport, Observed).
 */
public final class RiftBrain {
    public static final List<String> SPECIALISTS = List.of("sword", "axe", "mace", "crystal", "cart");
    public static final double PERFORMANCE_WEIGHT = 30.0, SWITCH_MARGIN = 12.0;
    public static final int MIN_HOLD_TICKS = 40;

    public enum Trait { SHIELD_USER, AIRBORNE, CRYSTAL_USER, CART_USER, SWORD_FIGHTER, MACE_USER, AXE_USER }

    /** What the bot could actually see of the opponent (held items, armor, movement). Hidden inventory is never passed in. */
    public record Observed(boolean holdsShield, boolean blocksOften, boolean airborneOften, boolean elytraWorn,
                           boolean holdsCrystalOrObsidian, boolean holdsMinecartOrFlameBow,
                           boolean holdsMace, boolean holdsAxe, boolean holdsSword) {}

    /** Outcome of one finished fight (or fight segment) for one specialist. */
    public record FightReport(String mode, double dealt, double taken, boolean won, boolean lost,
                              int mechanicsTried, int mechanicsOk) {}

    private static final class Perf { double score, weight; }

    private final Map<String, Perf> perf = new HashMap<>();
    private String current = "sword";
    private long since;
    private boolean started;

    // ---- opponent classification -------------------------------------------------------------
    public static Set<Trait> classify(Observed o) {
        EnumSet<Trait> t = EnumSet.noneOf(Trait.class);
        if (o == null) return t;
        if (o.holdsShield() || o.blocksOften()) t.add(Trait.SHIELD_USER);
        if (o.airborneOften() || o.elytraWorn()) t.add(Trait.AIRBORNE);
        if (o.holdsCrystalOrObsidian()) t.add(Trait.CRYSTAL_USER);
        if (o.holdsMinecartOrFlameBow()) t.add(Trait.CART_USER);
        if (o.holdsMace()) t.add(Trait.MACE_USER);
        if (o.holdsAxe()) t.add(Trait.AXE_USER);
        if (o.holdsSword()) t.add(Trait.SWORD_FIGHTER);
        return t;
    }

    /** Score added to each specialist because of the opponent's style. Only ever a bonus on top of availability. */
    public static Map<String, Double> counterBonus(Set<Trait> traits) {
        Map<String, Double> b = new LinkedHashMap<>();
        for (String m : SPECIALISTS) b.put(m, 0.0);
        if (traits.contains(Trait.SHIELD_USER)) {
            b.merge("axe", 25.0, Double::sum);                                            // axe disables shields
            b.merge("sword", -25.0, Double::sum);                                         // a sword into a shield does nothing
        }
        if (traits.contains(Trait.AIRBORNE)) b.merge("mace", 20.0, Double::sum);          // mace punishes air time
        if (traits.contains(Trait.CRYSTAL_USER)) b.merge("crystal", 12.0, Double::sum);   // crystal counterplay (denial, trades)
        if (traits.contains(Trait.CART_USER)) b.merge("sword", 15.0, Double::sum);        // close the gap: carts are weak up close
        if (traits.contains(Trait.SWORD_FIGHTER)) b.merge("sword", 8.0, Double::sum);     // sprint-reset play
        if (traits.contains(Trait.MACE_USER)) b.merge("axe", 6.0, Double::sum);           // axe shield/stun pressure when they dive
        return b;
    }

    // ---- measured performance ----------------------------------------------------------------
    /** Per-fight score in [-1, 1]: result 60%, damage balance 30%, execution accuracy 10%. */
    public static double fightScore(FightReport r) {
        double result = r.won() ? 1 : r.lost() ? -1 : 0;
        double balance = Math.tanh((r.dealt() - r.taken()) / 10.0);
        double acc = r.mechanicsTried() <= 0 ? 0 : (2.0 * r.mechanicsOk() / r.mechanicsTried() - 1.0);
        return 0.6 * result + 0.3 * balance + 0.1 * acc;
    }

    public void record(FightReport r) {
        if (!SPECIALISTS.contains(r.mode())) return;
        Perf p = perf.computeIfAbsent(r.mode(), k -> new Perf());
        double s = fightScore(r);
        double w = 1.0;
        p.score = (p.score * p.weight * 0.9 + s * w) / (p.weight * 0.9 + w);   // newer fights count more
        p.weight = p.weight * 0.9 + w;
    }

    /** Measured performance, shrunk toward 0 so one fight cannot dominate: weight / (weight + 2). */
    public double performance(String mode) {
        Perf p = perf.get(mode);
        return p == null ? 0.0 : p.score * p.weight / (p.weight + 2.0);
    }

    public void resetOpponent() { perf.clear(); }

    // ---- ranking and choice ------------------------------------------------------------------
    /** Specialist totals. Unavailable specialists (situational score <= 0) stay at 0 whatever their record says. */
    public Map<String, Double> rank(RiftTactics.Situation s, RiftOpponentProfile prof, Set<Trait> traits) {
        Set<Trait> tr = traits == null ? Set.of() : traits;
        boolean hadShieldFlag = s.enemyHasShield;
        if (tr.contains(Trait.SHIELD_USER)) s.enemyHasShield = true;       // observed shield: the situation must know it
        Map<String, Double> base;
        try { base = RiftTactics.scoreSpecialists(s, prof); } finally { s.enemyHasShield = hadShieldFlag; }
        Map<String, Double> counter = counterBonus(tr);
        Map<String, Double> out = new LinkedHashMap<>();
        for (String m : SPECIALISTS) {
            double b = base.getOrDefault(m, 0.0);
            if (m.equals("crystal")) b = Math.max(b, base.getOrDefault("anchor", 0.0));
            if (b <= 0) { out.put(m, 0.0); continue; }
            // an available specialist keeps a floor of 1 so counters and records can lower it but never mark it unavailable
            out.put(m, Math.max(1.0, b + counter.getOrDefault(m, 0.0) + PERFORMANCE_WEIGHT * performance(m)));
        }
        return out;
    }

    /** True when the opponent is baiting and the right move is to wait (a separate state, not a specialist). */
    public static boolean shouldWaitBait(RiftTactics.Situation s, RiftOpponentProfile prof) {
        return RiftTactics.scoreSpecialists(s, prof).getOrDefault("wait_bait", 0.0) > 0;
    }

    /** One decision per call. The current specialist is kept unless another is clearly better after the minimum hold time. */
    public String update(long gameTick, RiftTactics.Situation s, RiftOpponentProfile prof, Set<Trait> traits) {
        Map<String, Double> scores = rank(s, prof, traits);
        if (!started) {                       // first decision: nothing to hold yet, take the best, then hold it
            started = true; since = gameTick;
            String best = null; double bv = 0;
            for (var e : scores.entrySet()) if (e.getValue() > bv) { bv = e.getValue(); best = e.getKey(); }
            current = best == null ? "sword" : best;
            return current;
        }
        int held = (int) Math.min(Integer.MAX_VALUE, Math.max(0, gameTick - since));
        String pick = RiftTactics.chooseWithHysteresis(scores, current, held, SWITCH_MARGIN, MIN_HOLD_TICKS);
        // never stay on a specialist that has become unavailable
        if (scores.getOrDefault(pick, 0.0) <= 0) {
            String best = null; double bv = 0;
            for (var e : scores.entrySet()) if (e.getValue() > bv) { bv = e.getValue(); best = e.getKey(); }
            pick = best == null ? "sword" : best;
        }
        if (!pick.equals(current)) { current = pick; since = gameTick; }
        return current;
    }

    public String current() { return current; }
}

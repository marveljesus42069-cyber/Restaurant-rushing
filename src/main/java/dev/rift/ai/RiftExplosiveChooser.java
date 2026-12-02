package dev.rift.ai;

import java.util.*;

/**
 * Expected-value chooser for explosive pressure (pure). AUTO compares one, two, three and four anchors, crystal pressure,
 * a sword/axe follow-up, a mace conversion and (when nothing damaging is worth it) a pearl to keep position, then picks the best
 * LEGITIMATE option. All damage numbers come from vanilla formulas computed by the caller (RiftCombatMath); nothing is invented here.
 */
public final class RiftExplosiveChooser {
    public enum Option { NONE, ANCHOR_1, ANCHOR_2, ANCHOR_3, ANCHOR_4, CRYSTAL, MELEE_FOLLOWUP, MACE_CONVERSION, PEARL_REPOSITION }

    /** dmgToEnemy/dmgToSelf are what vanilla would deal AFTER armor and enchants; ticks = time the option keeps RIFT committed. */
    public record Offer(Option option, double dmgToEnemy, double dmgToSelf, int ticks, double successProb, int resourceCost, boolean available) {}

    public record Situation(double enemyHealth, double enemyAbsorption, boolean enemyHasTotem, double selfHealth, double selfAbsorption,
                            boolean selfTotemEquipped, int selfSpareTotems, boolean enemyTrapped, boolean enemyLikelyEscape,
                            boolean enemyAboutToPearl, boolean enemyLikelyReplaceTotem, boolean anchorObstructed, boolean pearlAvailable) {}

    public record Scored(Option option, double value, String note) {}
    public record Choice(Option option, double value, String reason, List<Scored> ranked) {}

    /** Number of anchors an option fires (0 for non-anchor options). */
    public static int anchors(Option o) { return switch (o) { case ANCHOR_1 -> 1; case ANCHOR_2 -> 2; case ANCHOR_3 -> 3; case ANCHOR_4 -> 4; default -> 0; }; }

    /** Success probability after what we can SEE of the opponent: trapped helps, escape/pearl hurt longer sequences. */
    static double adjusted(Offer o, Situation s) {
        double p = o.successProb(); int n = anchors(o.option());
        if (n > 0) {
            if (s.anchorObstructed()) return 0.0;
            if (s.enemyTrapped()) p = Math.min(1.0, p * 1.15);
            if (s.enemyLikelyEscape()) p *= 1.0 - 0.22 * (n - 1);
            if (s.enemyAboutToPearl()) p *= n >= 3 ? 0.45 : 0.8;
        }
        if (o.option() == Option.CRYSTAL && s.enemyLikelyEscape()) p *= 0.9;
        return Math.max(0.0, Math.min(1.0, p));
    }

    public static Choice choose(Situation s, List<Offer> offers) {
        List<Scored> ranked = new ArrayList<>();
        double enemyLife = s.enemyHealth() + s.enemyAbsorption();
        for (Offer o : offers) {
            if (!o.available()) continue;
            if (o.option() == Option.NONE) continue;
            double p = adjusted(o, s);
            if (o.option() == Option.PEARL_REPOSITION) {
                if (!s.pearlAvailable()) continue;
                ranked.add(new Scored(o.option(), 1.0 - o.resourceCost() * 0.5, "keep position, no damage taken")); continue;
            }
            double v = p * o.dmgToEnemy() - 1.25 * o.dmgToSelf() - 0.15 * o.ticks() - o.resourceCost() * 0.5;
            String note = "";
            if (o.dmgToEnemy() >= enemyLife) {      // if it lands, it kills (or pops): worth its success probability
                // an enemy about to replace a totem makes a pop worth less: the follow-up must land inside the replacement window
                double kill = s.enemyHasTotem() ? (s.enemyLikelyReplaceTotem() ? 4.0 : 8.0) : 100.0;
                v += kill * p; note = s.enemyHasTotem() ? "forces a pop" : "kills";
            }
            // RIFT's own survival with the totems it really has
            int totems = (s.selfTotemEquipped() ? 1 : 0) + Math.max(0, s.selfSpareTotems());
            int[] r = RiftTotemController.simulateSequence(new double[]{o.dmgToSelf()}, s.selfHealth(), s.selfAbsorption(), s.selfTotemEquipped() ? 1 : 0);
            if (r[1] == 1) { v -= 1000; note = "would kill us"; }
            else if (r[0] > 0) { v -= 12.0 * r[0] * (totems <= 1 ? 2 : 1); note += " costs a totem"; }
            ranked.add(new Scored(o.option(), v, note.trim()));
        }
        ranked.sort((a, b) -> Double.compare(b.value(), a.value()));
        if (ranked.isEmpty() || ranked.get(0).value() <= 0.0) return new Choice(Option.NONE, 0.0, "nothing worth doing", ranked);
        Scored best = ranked.get(0);
        return new Choice(best.option(), best.value(), best.note().isEmpty() ? "best expected value" : best.note(), ranked);
    }
}

package dev.rift.ai;

import java.util.*;

/**
 * Pure-Java decision layer: priority arbiter, AUTO specialist selector and combo planner.
 * Inputs are plain snapshots, so every decision is reproducible and unit tested.
 * The Minecraft side only fills a {@link Situation} and executes the returned action.
 */
public final class RiftTactics {
    private RiftTactics() {}

    // ---- situation ------------------------------------------------------------------------
    public static final class Situation {
        public double selfHealth = 20, selfAbsorption, enemyHealth = 20, distance = 4;
        public boolean selfHasTotemOffhand = true, selfHasSpareTotem, enemyHasTotem = true;
        public boolean enemyBlocking, enemyHasShield, enemyAirborne, enemyOnGround = true, enemyTrapped;
        public double elevationAdvantage;           // our Y minus theirs
        public int enemyArmorValue = 20;
        public boolean haveSword = true, haveAxe, haveMace, haveWindCharge, haveElytra, haveCrystals, haveObsidian,
                haveAnchors, haveGlowstone, haveBow, haveFlameBow, haveCrossbowLoaded, haveFlintSteel, haveTntMinecart, haveRails,
                havePearl, haveGoldenApple;
        public boolean inNether, clearSky = true, lineOfSight = true;
        public double incomingLethalThreat;         // estimated damage arriving within ~1s (crystal, anchor, arrow, mace)
        public double selfCrystalDamageIfPlaced, enemyCrystalDamageIfPlaced;
        public boolean cooldownReady = true;
        public String currentSpecialist = "sword";
        public int ticksInCurrentSpecialist = 999;
        public boolean enemyRetreating;
    }

    // ---- priority arbiter -----------------------------------------------------------------
    public enum Action {
        RESTORE_TOTEM, ESCAPE_LETHAL, HEAL, STOP_SELF_DAMAGE, DEFEND_PROJECTILE,
        SWORD, AXE, MACE, CRYSTAL, ANCHOR, CART, WAIT_BAIT, RECOVER, PEARL_ESCAPE
    }

    public record Decision(Action action, double score, String reason) {}

    /**
     * Survival tiers strictly override offence: restore totem > escape lethal > stop self-damage > heal.
     * Only if none apply does tactical scoring pick an offensive specialist.
     */
    public static Decision decide(Situation s, Map<String, Double> specialistScores) {
        if (!s.selfHasTotemOffhand && s.selfHasSpareTotem)
            return new Decision(Action.RESTORE_TOTEM, 1000, "offhand totem missing and a spare exists");
        double effective = s.selfHealth + s.selfAbsorption;
        if (s.incomingLethalThreat >= effective && !s.selfHasTotemOffhand)
            return new Decision(s.havePearl ? Action.PEARL_ESCAPE : Action.ESCAPE_LETHAL, 900, "incoming damage exceeds health with no totem");
        if (s.incomingLethalThreat >= effective && s.selfHasTotemOffhand && s.selfHasSpareTotem == false && effective < 8)
            return new Decision(Action.ESCAPE_LETHAL, 850, "lethal threat, only one totem left");
        if (s.selfCrystalDamageIfPlaced >= effective * 0.6 && s.enemyCrystalDamageIfPlaced < s.selfCrystalDamageIfPlaced)
            return new Decision(Action.STOP_SELF_DAMAGE, 800, "explosive trade is unfavourable");
        if (effective <= 7 && s.havePearl && s.distance < 4 && s.enemyHealth > effective)
            return new Decision(Action.PEARL_ESCAPE, 700, "low health, enemy healthier, pearl available");
        if (effective <= 8 && s.haveGoldenApple && s.distance > 5)
            return new Decision(Action.HEAL, 650, "low health with breathing room");
        // offence
        Map.Entry<String, Double> best = null;
        for (var e : specialistScores.entrySet()) if (best == null || e.getValue() > best.getValue()) best = e;
        if (best == null || best.getValue() <= 0) return new Decision(Action.SWORD, 1, "default pressure");
        return new Decision(Action.valueOf(best.getKey().toUpperCase(Locale.ROOT)), best.getValue(), "best tactical score");
    }

    // ---- AUTO specialist selection ----------------------------------------------------------
    /** Scores each specialist from the situation. Higher is better; <= 0 means unavailable/unsafe. */
    public static Map<String, Double> scoreSpecialists(Situation s, RiftOpponentProfile prof) {
        Map<String, Double> out = new LinkedHashMap<>();
        double pressure = 5.0;
        // SWORD: close range, no shield problem
        double sword = s.haveSword ? 40 : 0;
        if (s.distance <= 3.5) sword += 25; else if (s.distance > 6) sword -= 20;
        if (s.enemyBlocking || (prof != null && prof.isShieldUser())) sword -= 25;
        out.put("sword", sword);

        // AXE: shield users, close range
        double axe = s.haveAxe ? 20 : 0;
        if (s.haveAxe && (s.enemyBlocking || s.enemyHasShield || (prof != null && prof.isShieldUser()))) axe += 55;
        if (s.distance > 4) axe -= 20;
        out.put("axe", axe);

        // MACE: only with real altitude or a wind charge and a target on the ground or in the air below us
        double mace = 0;
        if (s.haveMace) {
            mace = 10;
            if (s.elevationAdvantage >= 3) mace += 45 + Math.min(20, s.elevationAdvantage * 2);
            else if (s.haveWindCharge && s.clearSky && s.distance < 8) mace += 30;
            else if (s.haveElytra && s.clearSky && s.distance > 8) mace += 15;
            if (s.enemyAirborne) mace -= 10;     // a flying target is hard to smash
            if (s.enemyTrapped) mace += 10;
        }
        out.put("mace", mace);

        // CRYSTAL: needs obsidian + crystals, and the trade must favour us
        double crystal = 0;
        if (s.haveCrystals && s.haveObsidian) {
            crystal = 20 + (s.enemyCrystalDamageIfPlaced - s.selfCrystalDamageIfPlaced) * 4.0;
            if (s.enemyTrapped) crystal += 20;
            if (s.enemyHealth <= s.enemyCrystalDamageIfPlaced) crystal += 40;
            if (s.selfCrystalDamageIfPlaced >= s.selfHealth + s.selfAbsorption) crystal = 0;
            if (prof != null && prof.spamsCrystals()) crystal += 5;
        }
        out.put("crystal", crystal);

        // ANCHOR: only outside the Nether, needs glowstone
        double anchor = 0;
        if (s.haveAnchors && s.haveGlowstone && !s.inNether) {
            anchor = 15 + (s.enemyCrystalDamageIfPlaced - s.selfCrystalDamageIfPlaced) * 3.0;
            if (s.enemyTrapped) anchor += 15;
            if (s.selfCrystalDamageIfPlaced >= s.selfHealth + s.selfAbsorption) anchor = 0;
        }
        out.put("anchor", anchor);

        // CART: long range, clear line of sight, resources present
        double cart = 0;
        boolean instaOk = s.haveFlameBow && s.haveTntMinecart && s.haveRails;
        boolean xbowOk = s.haveCrossbowLoaded && s.haveFlintSteel && s.haveTntMinecart && s.haveRails;
        if ((instaOk || xbowOk) && s.lineOfSight && s.distance >= 9 && s.distance <= 25) cart = 45 + Math.min(15, (s.distance - 9));
        out.put("cart", cart);

        // Baiting: opponent waits for us to commit, so wait instead of attacking (only when we are not under pressure)
        double bait = 0;
        if (prof != null && prof.waitsForFirstHit() && s.distance < 4.5 && !s.cooldownReady) bait = 30;
        out.put("wait_bait", bait);
        return out;
    }

    /** Applies hysteresis so AUTO does not flip specialists every few ticks (no weapon-switch loops). */
    public static String chooseWithHysteresis(Map<String, Double> scores, String current, int ticksInCurrent, double margin, int minHoldTicks) {
        String best = current; double bs = scores.getOrDefault(current, 0.0);
        for (var e : scores.entrySet()) if (e.getValue() > bs) { best = e.getKey(); bs = e.getValue(); }
        if (best.equals(current)) return current;
        double cur = scores.getOrDefault(current, 0.0);
        if (ticksInCurrent < minHoldTicks && cur > 0) return current;       // still holding the minimum time
        if (bs - cur < margin) return current;                             // not clearly better
        return best;
    }

    // ---- combo planner ----------------------------------------------------------------------
    public enum StepResult { PENDING, CONFIRMED, FAILED }

    public static final class Step {
        public final String name; public final int timeoutTicks;
        public final java.util.function.Predicate<Situation> entry;   // may we start this step?
        public final java.util.function.Function<Situation, StepResult> check; // did it succeed?
        public Step(String name, int timeoutTicks, java.util.function.Predicate<Situation> entry,
                    java.util.function.Function<Situation, StepResult> check) {
            this.name = name; this.timeoutTicks = timeoutTicks; this.entry = entry; this.check = check;
        }
    }

    /**
     * A multi-step combo that only advances when the previous step is CONFIRMED, aborts when a step fails or
     * times out, and aborts whenever the abort predicate (survival) fires. Never forces a combo after its setup failed.
     */
    public static final class Combo {
        public enum State { IDLE, RUNNING, DONE, ABORTED }
        public final String name; private final List<Step> steps; private final java.util.function.Predicate<Situation> abort;
        private int index, ticks; private State state = State.IDLE; private String abortReason = "";

        public Combo(String name, List<Step> steps, java.util.function.Predicate<Situation> abort) {
            this.name = name; this.steps = List.copyOf(steps); this.abort = abort;
        }
        public State state() { return state; }
        public String abortReason() { return abortReason; }
        public String currentStep() { return state == State.RUNNING ? steps.get(index).name : ""; }

        /** Try to start; refuses when the first step's entry conditions fail. */
        public boolean start(Situation s) {
            if (state == State.RUNNING || !steps.get(0).entry.test(s)) return false;
            index = 0; ticks = 0; state = State.RUNNING; abortReason = ""; return true;
        }

        public State tick(Situation s) {
            if (state != State.RUNNING) return state;
            if (abort.test(s)) return fail("survival abort");
            Step st = steps.get(index); ticks++;
            switch (st.check.apply(s)) {
                case CONFIRMED -> {
                    index++; ticks = 0;
                    if (index >= steps.size()) { state = State.DONE; return state; }
                    if (!steps.get(index).entry.test(s)) return fail("entry failed for " + steps.get(index).name);
                }
                case FAILED -> { return fail(st.name + " failed"); }
                default -> { if (ticks > st.timeoutTicks) return fail(st.name + " timed out"); }
            }
            return state;
        }
        private State fail(String why) { state = State.ABORTED; abortReason = why; return state; }
    }
}

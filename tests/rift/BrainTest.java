import dev.rift.ai.*;
import dev.rift.ai.RiftTactics.*;
import java.util.*;

public class BrainTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }

    public static void main(String[] x) {
        // ---- opponent profile
        RiftOpponentProfile p = new RiftOpponentProfile();
        p.tick(100); p.observeStrafe(1);
        check(p.predictedStrafe() == 0, "one observation is not a habit");
        for (int i = 0; i < 8; i++) { p.tick(100 + i * 10); p.observeStrafe(1); }
        check(p.predictedStrafe() == 1, "repeated right strafe is predicted");
        for (int i = 0; i < 20; i++) { p.tick(300 + i * 10); p.observeStrafe(-1); }
        check(p.predictedStrafe() == -1, "pattern flips when opponent changes");
        p.tick(5000);
        check(p.predictedStrafe() == 0, "old habit fades with time");
        RiftOpponentProfile q = new RiftOpponentProfile();
        for (int i = 0; i < 8; i++) { q.tick(i * 5); q.observeShield(true); }
        check(q.isShieldUser(), "shield user recognised");
        RiftOpponentProfile q2 = new RiftOpponentProfile(); q2.deserialize(q.serialize()); q2.tick(40);
        check(q2.isShieldUser(), "profile persists through serialisation");

        // ---- explosion math (monotonic + bounded + known behaviours)
        double near = RiftCombatMath.explosionRawDamage(6, 1, 1), far = RiftCombatMath.explosionRawDamage(6, 8, 1);
        check(near > far && far > 0, "closer explosion hurts more");
        check(RiftCombatMath.explosionRawDamage(6, 12, 1) == 0, "no damage at/after blast radius");
        check(RiftCombatMath.explosionRawDamage(6, 1, 0) == 1.0 * (0 + 0) / 2 * 7 * 12 + 1.0, "zero exposure -> only base 1");
        double raw = RiftCombatMath.explosionRawDamage(6, 0, 1);
        double reduced = RiftCombatMath.explosionDamage(6, 0, 1, 2, 20, 12, 16, 0);
        check(reduced < raw * 0.4, "netherite + Prot IV cuts a point-blank crystal heavily");
        check(RiftCombatMath.explosionDamage(6, 0, 1, 3, 0, 0, 0, 0) > RiftCombatMath.explosionDamage(6, 0, 1, 2, 0, 0, 0, 0), "hard difficulty hurts more");
        check(RiftCombatMath.tradeValue(30, 25, 20, 20, false, false) < 0, "never trade into own death without totem");
        check(RiftCombatMath.tradeValue(25, 3, 20, 20, false, true) > 50, "kill with low self-damage is a great trade");

        // ---- mace
        check(!RiftCombatMath.maceSmashPossible(10, false, true, false, false), "no smash while grounded");
        check(!RiftCombatMath.maceSmashPossible(10, true, false, false, false), "no smash while elytra gliding");
        check(!RiftCombatMath.maceSmashPossible(10, false, false, true, false), "no smash with slow falling");
        check(!RiftCombatMath.maceSmashPossible(1.2, false, false, false, false), "needs more than 1.5 fall distance");
        check(RiftCombatMath.maceSmashPossible(6, false, false, false, false), "genuine fall allows smash");
        check(RiftCombatMath.maceBonusDamage(3, 0) == 12 && RiftCombatMath.maceBonusDamage(8, 0) == 22 && RiftCombatMath.maceBonusDamage(10, 0) == 24, "mace bonus tiers 4/2/1 per block");
        check(RiftCombatMath.fallDamageIfMiss(10) == 7, "miss costs fall damage");
        check(RiftCombatMath.smashValue(25, 0, 0.3, 6) < 0, "deadly miss risk rejects the smash");
        check(RiftCombatMath.peakHeight(0.5) > 1.0 && RiftCombatMath.ticksToFall(10) > 10, "wind-charge arc estimates are sane");

        check(RiftCombatMath.bowPower(20) == 1.0 && RiftCombatMath.bowPower(10) < 0.5 && RiftCombatMath.bowPower(5) < RiftCombatMath.bowPower(10), "bow power follows the vanilla draw curve (full at 20 ticks)");
        check(RiftCombatMath.arrowGravityLift(20, 1.0) > RiftCombatMath.arrowGravityLift(8, 1.0), "farther shots need more lift");
        // ---- arbiter: survival overrides offence
        Situation s = new Situation(); s.selfHasTotemOffhand = false; s.selfHasSpareTotem = true;
        Map<String, Double> sc = RiftTactics.scoreSpecialists(s, null);
        check(RiftTactics.decide(s, sc).action() == Action.RESTORE_TOTEM, "totem restore beats any attack");
        s = new Situation(); s.selfHealth = 5; s.selfHasTotemOffhand = false; s.incomingLethalThreat = 12; s.havePearl = true;
        check(RiftTactics.decide(s, RiftTactics.scoreSpecialists(s, null)).action() == Action.PEARL_ESCAPE, "lethal threat triggers escape");

        // ---- specialist selection
        s = new Situation(); s.haveAxe = true; s.enemyBlocking = true; s.distance = 2.5;
        Decision d = RiftTactics.decide(s, RiftTactics.scoreSpecialists(s, null));
        check(d.action() == Action.AXE, "shield user -> axe pressure");
        s = new Situation(); s.haveMace = true; s.haveWindCharge = true; s.elevationAdvantage = 6; s.distance = 5;
        check(RiftTactics.decide(s, RiftTactics.scoreSpecialists(s, null)).action() == Action.MACE, "height advantage -> mace");
        s = new Situation(); s.haveFlameBow = true; s.haveTntMinecart = true; s.haveRails = true; s.distance = 16;
        check(RiftTactics.decide(s, RiftTactics.scoreSpecialists(s, null)).action() == Action.CART, "long range line of sight -> cart");
        s.lineOfSight = false;
        check(RiftTactics.decide(s, RiftTactics.scoreSpecialists(s, null)).action() != Action.CART, "no line of sight -> no cart");
        s = new Situation(); s.haveCrystals = true; s.haveObsidian = true; s.selfCrystalDamageIfPlaced = 25; s.enemyCrystalDamageIfPlaced = 9;
        check(RiftTactics.decide(s, RiftTactics.scoreSpecialists(s, null)).action() == Action.STOP_SELF_DAMAGE, "unfavourable crystal trade is refused");
        s = new Situation(); s.haveAnchors = true; s.haveGlowstone = true; s.inNether = true; s.enemyCrystalDamageIfPlaced = 20;
        check(RiftTactics.scoreSpecialists(s, null).get("anchor") == 0, "anchors are not used in the Nether");

        // ---- hysteresis (no switch loops)
        Map<String, Double> m = new LinkedHashMap<>(); m.put("sword", 50.0); m.put("axe", 55.0);
        check(RiftTactics.chooseWithHysteresis(m, "sword", 3, 10, 20).equals("sword"), "marginal improvement does not switch");
        m.put("axe", 90.0);
        check(RiftTactics.chooseWithHysteresis(m, "sword", 3, 10, 20).equals("sword"), "minimum hold time respected");
        check(RiftTactics.chooseWithHysteresis(m, "sword", 30, 10, 20).equals("axe"), "clear and held -> switch");

        // ---- combo planner
        int[] stage = {0};
        Combo c = new Combo("axe-disable-then-mace", List.of(
                new Step("axe hit", 10, st -> st.haveAxe, st -> stage[0] >= 1 ? StepResult.CONFIRMED : StepResult.PENDING),
                new Step("shield disabled", 20, st -> true, st -> stage[0] >= 2 ? StepResult.CONFIRMED : stage[0] < 0 ? StepResult.FAILED : StepResult.PENDING),
                new Step("mace smash", 30, st -> st.haveMace, st -> stage[0] >= 3 ? StepResult.CONFIRMED : StepResult.PENDING)),
                st -> st.selfHealth < 6);
        Situation cs = new Situation(); cs.haveAxe = true; cs.haveMace = true;
        check(c.start(cs), "combo starts with entry conditions met");
        stage[0] = 1; c.tick(cs); check(c.currentStep().equals("shield disabled"), "advances only after confirmation");
        stage[0] = 3; c.tick(cs); c.tick(cs);
        check(c.state() == Combo.State.DONE, "combo completes when every step confirmed");
        Combo c2 = new Combo("t", List.of(new Step("a", 3, st -> true, st -> StepResult.PENDING)), st -> false);
        c2.start(cs); for (int i = 0; i < 5; i++) c2.tick(cs);
        check(c2.state() == Combo.State.ABORTED && c2.abortReason().contains("timed out"), "unconfirmed step times out instead of forcing the combo");
        Combo c3 = new Combo("s", List.of(new Step("a", 50, st -> true, st -> StepResult.PENDING)), st -> st.selfHealth < 6);
        c3.start(cs); Situation low = new Situation(); low.selfHealth = 4; c3.tick(low);
        check(c3.state() == Combo.State.ABORTED, "survival abort stops a flashy combo");
        Situation noMace = new Situation(); noMace.haveAxe = true;
        Combo c4 = new Combo("e", List.of(new Step("a", 5, st -> st.haveMace, st -> StepResult.PENDING)), st -> false);
        check(!c4.start(noMace), "combo refuses to start without required equipment");

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}

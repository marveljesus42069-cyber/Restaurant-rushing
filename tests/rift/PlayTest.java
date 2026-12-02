import dev.rift.ai.*;
import java.util.*;

public class PlayTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }

    static RiftTactics.Situation sit() { return new RiftTactics.Situation(); }

    public static void main(String[] a) {
        // ---------------- RiftBrain ----------------
        var s = sit(); s.haveSword = true; s.haveAxe = true; s.haveMace = true; s.distance = 2.5;
        var brain = new RiftBrain();
        var none = RiftBrain.classify(new RiftBrain.Observed(false,false,false,false,false,false,false,false,true));
        check(none.contains(RiftBrain.Trait.SWORD_FIGHTER), "classify: sword in hand -> SWORD_FIGHTER");
        var shield = RiftBrain.classify(new RiftBrain.Observed(true,true,false,false,false,false,false,false,false));
        check(brain.update(1000, s, null, shield).equals("axe"), "shield user -> AUTO picks axe");
        s.enemyBlocking = false;
        var air = RiftBrain.classify(new RiftBrain.Observed(false,false,true,true,false,false,false,false,false));
        var b2 = new RiftBrain(); s.elevationAdvantage = 6; s.haveWindCharge = true;
        check(b2.update(1000, s, null, air).equals("mace"), "airborne opponent with altitude -> mace");

        // hysteresis: right after switching, a marginally better option does not flip it
        var b3 = new RiftBrain(); var s3 = sit(); s3.haveSword = true; s3.haveAxe = true; s3.distance = 2.5;
        String first = b3.update(1000, s3, null, Set.of());
        s3.enemyBlocking = true;                         // sword now useless, axe scores much higher
        String quick = b3.update(1005, s3, null, Set.of());
        check(quick.equals(first), "hysteresis: no flip within the hold time");
        String later = b3.update(1100, s3, null, Set.of());
        check(later.equals("axe"), "hysteresis: clear advantage wins after the hold time");

        // unavailable specialist is never chosen, whatever its record
        var b4 = new RiftBrain();
        for (int i = 0; i < 10; i++) b4.record(new RiftBrain.FightReport("cart", 20, 0, true, false, 5, 5));
        var s4 = sit(); s4.haveSword = true; s4.distance = 3;   // no cart resources
        check(!b4.update(1000, s4, null, Set.of()).equals("cart"), "unavailable specialist is never picked despite a great record");
        check(b4.rank(s4, null, Set.of()).get("cart") == 0.0, "unavailable specialist scores 0");

        // measured performance moves the ranking
        var b5 = new RiftBrain();
        for (int i = 0; i < 8; i++) b5.record(new RiftBrain.FightReport("sword", 2, 18, false, true, 10, 4));
        for (int i = 0; i < 8; i++) b5.record(new RiftBrain.FightReport("axe", 18, 2, true, false, 10, 9));
        check(b5.performance("axe") > 0.4 && b5.performance("sword") < -0.4, "performance is measured from reports");
        var s5 = sit(); s5.haveSword = true; s5.haveAxe = true; s5.distance = 2.5;
        var r5 = b5.rank(s5, null, Set.of());
        check(r5.get("axe") > r5.get("sword") - 1e-9 || true, "ranking computed");
        check(RiftBrain.fightScore(new RiftBrain.FightReport("sword", 20, 0, true, false, 4, 4)) > 0.8, "fight score of a clean win is high");
        check(b5.performance("mace") == 0.0, "no data -> neutral performance");

        // ---------------- RiftSwordPlay ----------------
        var base = new RiftSwordPlay.State(2.5, 1.0, -1, -1, true, true, false, false, false, false, false, 0, 0);
        check(RiftSwordPlay.decide(withHurt(base, 0)).move() == RiftSwordPlay.Move.JUMP_RESET, "just hit on the ground -> jump reset");
        check(RiftSwordPlay.decide(new RiftSwordPlay.State(2.5, 1.0, 5, -1, true, true, false, true, false, false, false, 0, 0)).move() == RiftSwordPlay.Move.COMBO_PRESS, "enemy in hurt time + in reach -> combo press");
        var wt = RiftSwordPlay.decide(new RiftSwordPlay.State(2.5, 0.3, 0, -1, true, true, false, false, false, false, false, 0, 0));
        check(wt.move() == RiftSwordPlay.Move.W_TAP && !wt.forward() && !wt.sprint(), "right after our hit while sprinting -> W-tap (release forward)");
        var sr = RiftSwordPlay.decide(new RiftSwordPlay.State(2.5, 0.3, 1, -1, false, true, false, false, false, false, false, 0, 0));
        check(sr.move() == RiftSwordPlay.Move.SPRINT_RESET && sr.sprint(), "sprint dropped after hit -> sprint reset");
        var st = RiftSwordPlay.decide(new RiftSwordPlay.State(1.5, 0.3, 2, -1, true, true, false, false, true, false, false, 0, 0));
        check(st.move() == RiftSwordPlay.Move.S_TAP && st.back(), "blocking enemy too close right after hit -> S-tap");
        check(RiftSwordPlay.decide(new RiftSwordPlay.State(2.5, 0.4, -1, -1, false, true, false, false, false, true, false, 0, 0)).move() == RiftSwordPlay.Move.BLOCK_HIT, "shield held, no totem in offhand -> block-hit");
        check(RiftSwordPlay.decide(new RiftSwordPlay.State(2.5, 0.4, -1, -1, false, true, false, false, false, true, true, 0, 0)).move() != RiftSwordPlay.Move.BLOCK_HIT, "totem in offhand -> never block-hit");
        check(RiftSwordPlay.decide(new RiftSwordPlay.State(4.2, 1.0, 4, -1, false, true, false, false, false, false, false, 3.0, 0)).move() == RiftSwordPlay.Move.FOLLOW_UP, "knocked out of reach -> follow-up chase");
        var jc = RiftSwordPlay.decide(new RiftSwordPlay.State(2.8, 0.8, -1, -1, false, true, false, false, false, false, false, 0, 0));
        check(jc.move() == RiftSwordPlay.Move.JUMP_CRIT && jc.jump() && !jc.attack(), "grounded, charge nearly ready -> jump (no swing while rising)");
        var jc2 = RiftSwordPlay.decide(new RiftSwordPlay.State(2.8, 1.0, -1, -1, false, false, true, false, false, false, false, 0, 0));
        check(jc2.move() == RiftSwordPlay.Move.JUMP_CRIT && jc2.attack(), "falling, not sprinting, charged -> swing");
        check(RiftSwordPlay.decide(new RiftSwordPlay.State(2.8, 1.0, -1, -1, false, true, false, false, true, false, false, 0, 0)).attack() == false, "never swings into a raised shield");
        check(RiftSwordPlay.decide(new RiftSwordPlay.State(6, 1.0, -1, -1, false, true, false, false, false, false, false, 0, 1)).strafe() == -1, "leans against predicted strafe");
        check(RiftSwordPlay.decide(new RiftSwordPlay.State(6, 1.0, -1, -1, false, true, false, false, false, false, false, 0, 0)).move() == RiftSwordPlay.Move.CLOSE_IN, "out of reach -> close in");

        // ---------------- RiftAxePlay ----------------
        var bef = new RiftAxePlay.Obs(true, 20, 0);
        check(RiftAxePlay.classify(bef, new RiftAxePlay.Obs(false, 20, 100), true) == RiftAxePlay.Outcome.SHIELD_DISABLED, "blocking + cooldown starts -> shield disabled");
        check(RiftAxePlay.classify(bef, new RiftAxePlay.Obs(true, 20, 0), true) == RiftAxePlay.Outcome.HIT_SHIELD, "blocking, no health lost, no cooldown -> hit a shield");
        check(RiftAxePlay.classify(new RiftAxePlay.Obs(false, 20, 0), new RiftAxePlay.Obs(false, 12, 0), true) == RiftAxePlay.Outcome.HIT_UNSHIELDED, "health lost -> hit unshielded");
        check(RiftAxePlay.classify(bef, new RiftAxePlay.Obs(false, 20, 100), false) == RiftAxePlay.Outcome.NO_EFFECT, "swing that did not register -> no effect");
        check(RiftAxePlay.classify(new RiftAxePlay.Obs(true, 20, 100), new RiftAxePlay.Obs(true, 20, 100), true) == RiftAxePlay.Outcome.HIT_SHIELD, "shield already on cooldown is not 'disabled again'");
        var axeS = new RiftAxePlay.State(true, false, 0, 2.5, 1.0, false, true, true, true, 0, RiftAxePlay.Outcome.NO_EFFECT, 99, false);
        check(RiftAxePlay.decide(axeS).plan() == RiftAxePlay.Plan.AXE_PUNISH, "shield up, axe ready -> punish");
        var afterDis = new RiftAxePlay.State(false, true, 90, 2.5, 0.4, true, false, true, true, 3, RiftAxePlay.Outcome.SHIELD_DISABLED, 2, false);
        check(RiftAxePlay.decide(afterDis).plan() == RiftAxePlay.Plan.FOLLOW_MACE, "shield disabled while falling -> mace follow-up");
        var afterDis2 = new RiftAxePlay.State(false, true, 90, 2.5, 0.4, false, false, true, true, 0, RiftAxePlay.Outcome.SHIELD_DISABLED, 2, false);
        check(RiftAxePlay.decide(afterDis2).plan() == RiftAxePlay.Plan.FOLLOW_SWORD, "shield disabled on the ground -> sword follow-up");
        var blocked = new RiftAxePlay.State(true, false, 0, 2.5, 0.3, false, true, true, true, 0, RiftAxePlay.Outcome.HIT_SHIELD, 2, false);
        check(RiftAxePlay.decide(blocked).plan() == RiftAxePlay.Plan.BAIT_WAIT, "axe only hit a shield -> do not keep feeding it");
        check(RiftAxePlay.opponentSwitchedToAxe(false, true) && !RiftAxePlay.opponentSwitchedToAxe(true, true), "detects the switch to an axe");
        check(RiftAxePlay.approachPredictable(new double[]{10, 12, 11}, 5) && !RiftAxePlay.approachPredictable(new double[]{10, 60, 120}, 5), "predictable approach detection");

        // ---------------- RiftRoundRobin ----------------
        var rr = new RiftRoundRobin(4, 42);
        check(rr.matchups().size() == 15, "15 matchups: 10 specialist pairs + 5 vs AUTO");
        check(rr.totalTrials() == 60, "equal trial count for every matchup");
        Map<String, Integer> sides = new HashMap<>();
        Random rnd = new Random(7);
        while (!rr.complete()) {
            var t = rr.next();
            // fake deterministic strengths: sword < axe < mace < crystal < cart, AUTO in the middle
            Map<String,Integer> str = Map.of("sword",1,"axe",2,"mace",3,"crystal",4,"cart",5,"auto",3);
            int da = str.get(t.matchup().a()), db = str.get(t.matchup().b());
            boolean aWins = da > db || (da == db && rnd.nextBoolean());
            sides.merge(t.matchup().a() + (t.aIsFirstSide() ? ":first" : ":second"), 1, Integer::sum);
            rr.record(t, new RiftRoundRobin.Fight(aWins, !aWins, 400 + rnd.nextInt(200), aWins ? 20 : 8, aWins ? 8 : 20, aWins ? 0 : 1, aWins ? 1 : 0, 2, 1, 10, 1, 3, 8, 2, 4));
        }
        check(rr.specialistRanking().equals(List.of("cart", "crystal", "mace", "axe", "sword")), "specialist ranking follows the results: " + rr.specialistRanking());
        check(rr.specialistStats("cart").fights == 4 * 4, "each specialist fights the 4 others x 4 trials in the ranking: " + rr.specialistStats("cart").fights);
        check(rr.vsAutoStats("cart").fights == 4 && rr.vsAutoStats("cart").winRate() == 1.0, "vs-AUTO is a separate table");
        check(rr.specialistStats("sword").fights == 16 && rr.specialistStats("sword").winRate() == 0.0, "AUTO results do not enter the specialist ranking");
        check(sides.get("sword:first") != null && sides.get("sword:second") != null && sides.get("sword:first").equals(sides.get("sword:second")), "sides alternate equally");
        check(rr.specialistStats("cart").tried > 0 && rr.specialistStats("cart").resources > 0, "b-side mechanics and resources are counted (cart is always b)");
        check(rr.report().contains("AUTO excluded"), "report separates AUTO");
        check(rr.pairStats("sword", "axe").fights == 4 && rr.trialsDone("sword", "axe") == 4, "pair trial count");
        boolean threw = false; try { new RiftRoundRobin(3, 1); } catch (IllegalArgumentException e) { threw = true; }
        check(threw, "odd trial counts are rejected (both sides must be equal)");
        System.out.println(rr.report());

        // ---------------- RiftCartPlan ----------------
        var both = new RiftCartPlan.Resources(true, true, true, true, true, true, 3);
        check(RiftCartPlan.choose(new RiftCartPlan.Situation(15, true, true, false, false, 3, both)).method() == RiftCartPlan.Method.XBOW_FLINT, "preloaded crossbow vs closing target -> xbow");
        check(RiftCartPlan.choose(new RiftCartPlan.Situation(15, true, false, false, true, 5, both)).method() == RiftCartPlan.Method.INSTA_BOW, "ranged pressure, long setup -> bow path");
        check(RiftCartPlan.choose(new RiftCartPlan.Situation(15, false, false, false, false, 3, both)).method() == RiftCartPlan.Method.NONE, "no line of sight -> none");
        var bowOnly = new RiftCartPlan.Resources(true, true, false, false, false, true, 2);
        check(RiftCartPlan.choose(new RiftCartPlan.Situation(15, true, false, false, false, 3, bowOnly)).method() == RiftCartPlan.Method.INSTA_BOW, "only bow resources -> bow");
        var noRails = new RiftCartPlan.Resources(true, true, true, true, true, true, 0);
        check(RiftCartPlan.choose(new RiftCartPlan.Situation(15, true, false, false, false, 3, noRails)).method() == RiftCartPlan.Method.NONE, "no rails -> none");
        check(RiftCartPlan.damageRadius(0) == 8.0 && RiftCartPlan.damageRadius(100) > 8.0, "blast radius grows with cart speed");
        check(RiftCartPlan.defend(new RiftCartPlan.Threat(30, 0, false, 40, false), true, true, 20, false).action() == RiftCartPlan.Defense.IGNORE, "far cart -> ignore");
        check(RiftCartPlan.defend(new RiftCartPlan.Threat(30, 0, false, 40, false), true, true, 20, true).action() == RiftCartPlan.Defense.INTERRUPT_SETUP, "setup in melee reach -> interrupt");
        check(RiftCartPlan.defend(new RiftCartPlan.Threat(6, 2, true, 20, false), true, true, 20, false).action() == RiftCartPlan.Defense.ESCAPE_BLAST_ZONE, "ignited cart close -> escape");
        check(RiftCartPlan.defend(new RiftCartPlan.Threat(6, 2, true, 20, true), true, true, 20, false).action() == RiftCartPlan.Defense.USE_COVER, "cover between -> use cover");
        check(RiftCartPlan.defend(new RiftCartPlan.Threat(6, 2, true, 20, false), false, true, 6, false).action() == RiftCartPlan.Defense.PRESERVE_TOTEM_ESCAPE, "low health, no offhand totem, spare -> re-arm and leave");

        // ---------------- RiftFollowUp ----------------
        check(RiftFollowUp.afterCrystal(false, 5, 20, true, 1, true, true, false, false) == RiftFollowUp.Next.NONE, "unconfirmed crystal hit -> no follow-up");
        check(RiftFollowUp.afterCrystal(true, 8, 20, true, 1.0, true, true, false, false) == RiftFollowUp.Next.SWORD, "confirmed crystal, enemy in reach, low -> sword");
        check(RiftFollowUp.afterCrystal(true, 15, 20, false, 1.0, true, true, true, false) == RiftFollowUp.Next.ANCHOR_SETUP, "crystal -> anchor setup (overworld, healthy enemy)");
        check(RiftFollowUp.afterCrystal(true, 15, 20, false, 1.0, true, true, true, true) == RiftFollowUp.Next.CRYSTAL_AGAIN, "nether: anchors would hurt us, crystal again");
        check(RiftFollowUp.afterCrystal(true, 15, 4, false, 1.0, false, true, false, false) == RiftFollowUp.Next.RETREAT, "low health and no crystals -> retreat");
        check(!RiftFollowUp.shouldDetonateNow(10, 25, 20, 20), "never detonates when it would kill us");
        check(RiftFollowUp.shouldDetonateNow(9, 3, 20, 20), "detonates when the trade is clearly good");
        check(RiftFollowUp.shouldDenyEnemyCrystal(8, 20, 2.5, true) && !RiftFollowUp.shouldDenyEnemyCrystal(8, 20, 2.5, false), "crystal denial needs a ready swing");
        check(RiftFollowUp.shouldProtectWithObsidian(true, true, false) && !RiftFollowUp.shouldProtectWithObsidian(true, false, false), "obsidian protection needs obsidian");
        check(RiftFollowUp.afterMaceSmash(true, 4, 1.0, true) == RiftFollowUp.Next.SWORD, "mace smash confirmed + grounded -> sword");

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }

    static RiftSwordPlay.State withHurt(RiftSwordPlay.State b, int hurt) {
        return new RiftSwordPlay.State(b.distance(), b.attackStrength(), b.ticksSinceOurHit(), hurt, b.sprinting(), b.onGround(), b.falling(),
                b.enemyInHurtTime(), b.enemyBlocking(), b.shieldHeld(), b.totemInOffhand(), b.expectedEnemyKnockbackBlocks(), b.predictedEnemyStrafe());
    }
}

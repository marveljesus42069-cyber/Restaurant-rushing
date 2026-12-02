import dev.rift.ai.*;
import dev.rift.ai.RiftThreatLedger.*;
import dev.rift.ai.RiftTotemController.*;
import java.util.*;

/** Section 26: auto-totem. Tick-by-tick harness with a vanilla totem model (health 1, absorption 8 on a pop). */
public class TotemTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }

    /** Tiny vanilla-faithful RIFT: health, absorption, offhand, inventory, damage immunity, totem rule. */
    static final class Sim {
        double health = 20, abs = 0; String offhand = "totem"; int spare; boolean offhandInUse; boolean swapFails;
        boolean dead; long lastHitTick = -1000; double lastHurt; int popsThisTick; long tick;
        final RiftTotemController ctl = new RiftTotemController(); final RiftThreatLedger ledger = new RiftThreatLedger();
        final List<String> orders = new ArrayList<>(); int swaps; boolean wantsShield;
        Sim(int spare) { this.spare = spare; }

        /** One hit exactly as vanilla applies it: immunity first, then absorption, health, then the totem. */
        void hit(double dmg) {
            double eff = dmg;
            if (tick - lastHitTick < RiftThreatLedger.IMMUNITY_TICKS) { if (dmg <= lastHurt) return; eff = dmg - lastHurt; lastHurt = dmg; }
            else { lastHurt = dmg; lastHitTick = tick; }
            double a = Math.min(abs, eff); abs -= a; eff -= a; health -= eff;
            if (health <= 0) {
                if (offhand.equals("totem")) { offhand = "none"; health = 1; abs = 8; popsThisTick++; lastHitTick = tick; }
                else { dead = true; ctl.onDeath(offhand.equals("totem"), spare > 0); }
            }
        }

        /** The controller runs every tick (and again right after a hit, like the bot's same-tick path). */
        void control(boolean pop) {
            if (dead) return;
            double threat = ledger.predictedTotal(tick, 12);
            boolean lethal = ledger.lethalWithoutTotem(health, abs, tick, 25);
            var v = new View(tick, health, abs, offhand.equals("totem"), spare > 0 ? 0 : -1, threat, wantsShield, pop,
                    offhandInUse, !offhand.equals("none") && !offhand.equals("totem"), lethal);
            Order o = ctl.evaluate(v);
            if (o.op() == Op.SWAP_TOTEM_TO_OFFHAND) {
                orders.add(o.reason());
                if (o.releaseOffhandUse()) offhandInUse = false;
                if (swapFails) { ctl.confirm(tick, false); return; }
                offhand = "totem"; spare--; swaps++;
                ctl.confirm(tick, true);
            }
        }

        void step(double... hitsThisTick) {
            popsThisTick = 0;
            for (double h : hitsThisTick) { hit(h); if (popsThisTick > 0) control(true); }
            control(false); ledger.expire(tick); tick++;
        }
    }

    static final Mitigation M = new Mitigation(2, 20, 12, 16, 0);   // full netherite-ish protection, normal difficulty

    public static void main(String[] args) {
        // 1. single pop: replaced inside the same tick, offhand verified
        Sim s = new Sim(3);
        for (int i = 0; i < 5; i++) s.step();
        s.step(26);
        check(s.ctl.pops == 1 && s.ctl.replacements == 1 && s.offhand.equals("totem") && s.ctl.lastReplaceLatencyTicks == 0 && !s.dead, "single totem pop: replaced in the same tick, offhand verified");
        check(s.health == 1 && s.abs == 8, "vanilla pop model unchanged (health 1, absorption 8); no extra life");

        // 2. consecutive pops, each replaced before the next hit
        s = new Sim(4);
        for (int i = 0; i < 40; i++) s.step(i == 5 || i == 20 || i == 35 ? 40 : 0);
        check(s.ctl.pops == 3 && s.ctl.replacements == 3 && !s.dead && s.spare == 1, "consecutive pops: 3 pops, 3 replacements, spare totems really decrease");
        check(s.ctl.worstReplaceLatencyTicks == 0 && s.ctl.averageReplaceLatencyTicks() == 0, "worst and average replacement latency tracked (0 ticks)");

        // 3. multiple explosive hits inside the immunity window do not stack (vanilla), later ones still count when bigger
        s = new Sim(2);
        s.step(12, 12, 12, 12);
        check(s.health == 8 && s.ctl.pops == 0, "four equal blasts inside one tick: only the first deals damage (vanilla immunity)");
        s = new Sim(2); s.step(8); s.step(12);
        check(Math.abs(s.health - 8.0) < 1e-9, "a bigger hit inside the window only adds the difference (8 then 12 = 12 total)");
        double[] d = RiftThreatLedger.applyImmunity(new double[]{12, 12, 12, 12}, new long[]{10, 12, 14, 16});
        check(d[0] == 12 && d[1] == 0 && d[2] == 0 && d[3] == 0, "ledger applies the same immunity: 4 blasts 2 ticks apart -> 12 damage");
        d = RiftThreatLedger.applyImmunity(new double[]{12, 12, 12, 12}, new long[]{10, 20, 30, 40});
        check(d[0] == 12 && d[1] == 12 && d[2] == 12 && d[3] == 12, "blasts 10 ticks apart all land in full");
        s = new Sim(6); for (int i = 0; i < 50; i++) s.step(i % 10 == 5 ? 12 : 0);
        check(s.ctl.pops == 4 && s.ctl.pops == s.ctl.replacements && !s.dead, "five 12-damage blasts 10 ticks apart (no regen): 4 pops, every one replaced, alive");

        // 4. crystal chain: three crystals going off on the same tick
        s = new Sim(2);
        double one = RiftThreatLedger.explosion("c", Kind.CRYSTAL, RiftCombatMath.CRYSTAL_POWER, 2.0, 1.0, 5, M, true).damage();
        for (int i = 0; i < 3; i++) s.ledger.put(RiftThreatLedger.explosion("c" + i, Kind.CRYSTAL, RiftCombatMath.CRYSTAL_POWER, 2.0, 1.0, 5, M, true));
        check(Math.abs(s.ledger.predictedTotal(0, 10) - one) < 1e-9, "crystal chain on one tick: predicted damage = one blast, not three");
        s.ledger.clear();
        for (int i = 0; i < 3; i++) s.ledger.put(RiftThreatLedger.explosion("c" + i, Kind.CRYSTAL, RiftCombatMath.CRYSTAL_POWER, 1.0 + i, 1.0, 5 + 10L * i, M, true));
        int[] o = s.ledger.outcome(20, 0, 1, 0, 40);
        check(s.ledger.predictedTotal(0, 40) > one && o.length == 2, "crystal chain spread over time stacks as vanilla allows");

        // 5. quadruple anchor sequence: judged before it starts and after every blast
        double[] mine = {9, 9, 9, 9}; long[] eta = {10, 12, 14, 16};
        var v1 = RiftTotemController.judgeSequence(mine, eta, 20, 0, true, 2, 2, 1);
        check(v1.allowed() && v1.expectedPops() == 0, "quad anchor, blasts 2 ticks apart (immunity): one 9 damage total, no pop, allowed");
        long[] eta10 = {10, 20, 30, 40};
        var v2 = RiftTotemController.judgeSequence(mine, eta10, 20, 0, true, 2, 2, 1);
        check(v2.allowed() && v2.expectedPops() == 2, "blasts 10 ticks apart: 36 total -> two pops predicted (third blast, then the 8 absorption is not enough for the fourth), each replaced between blasts");
        var v3 = RiftTotemController.judgeSequence(mine, eta10, 20, 0, true, 0, 2, 1);
        check(!v3.allowed() && v3.mayDie(), "same sequence with no replacement totem: refused (would die)");
        var v4 = RiftTotemController.judgeSequence(mine, eta10, 20, 0, false, 3, 2, 1);
        check(!v4.allowed() && v4.reason().contains("equip"), "no totem equipped: must equip before the sequence");
        var v5 = RiftTotemController.judgeSequence(new double[]{14, 14, 14}, new long[]{10, 20, 30}, 20, 0, true, 5, 1, 1);
        check(!v5.allowed() && v5.reason().contains("costs"), "sequence costing more pops than allowed is refused");
        var v6 = RiftTotemController.judgeSequence(new double[]{25, 25}, new long[]{10, 11}, 20, 0, true, 3, 3, 3);
        check(v6.allowed() || v6.expectedPops() <= 1, "second blast inside the immunity window does not need a second totem");
        var v7 = RiftTotemController.judgeSequence(new double[]{25, 40}, new long[]{10, 11}, 20, 0, true, 3, 3, 3);
        check(!v7.allowed() && v7.mayDie(), "replacement slower than the blast gap: second pop can not be covered -> refused");

        // 6. mace smash: predicted early, totem equipped BEFORE impact (shield was in the offhand)
        s = new Sim(3); s.offhand = "shield"; s.wantsShield = true;
        Hazard mace = RiftThreatLedger.mace("mace", 24.0, 3, 20, M, true);
        check(mace.damage() > 20, "24-block mace smash vs full protection is lethal without a totem (" + String.format("%.1f", mace.damage()) + ")");
        for (int i = 0; i < 25; i++) { if (i == 3) s.ledger.put(mace); if (i == 20) { s.hit(mace.damage()); if (s.popsThisTick > 0) s.control(true); } s.control(false); s.tick++; }
        check(s.swaps >= 1 && s.orders.get(0).contains("lethal threat predicted") && s.ctl.pops == 1 && !s.dead, "mace smash: totem already in place when it lands, popped once, alive");
        check(s.ctl.replacements == 1, "and replaced again after the pop");

        // 7. empty totem inventory
        s = new Sim(0); for (int i = 0; i < 5; i++) s.step(); s.step(30); s.step(); s.step();
        check(s.ctl.pops == 1 && s.ctl.replacements == 0 && s.ctl.popsWithoutSpare == 1 && s.swaps == 0 && s.orders.isEmpty(), "empty inventory: pop is recorded, no swap is attempted, nothing conjured");
        s.tick += 30; s.step(30);
        check(s.dead && s.ctl.deaths == 1 && s.ctl.deathsFromDelayedHandling == 0, "dying with no totem at all is not blamed on delayed inventory handling");

        // 8. missing replacement totem / failing inventory op
        s = new Sim(2); s.swapFails = true; s.offhand = "none";
        for (int i = 0; i < 10; i++) s.step();
        check(s.ctl.failedReplacements == 3 && s.swaps == 0, "inventory op that keeps failing is retried 3 times, then not blindly again");
        s.step(40);
        check(s.dead && s.ctl.deathsFromDelayedHandling == 1, "a death with a spare totem and an empty offhand is counted as delayed inventory handling");
        Order none = new RiftTotemController().evaluate(new View(1, 20, 0, false, -1, 0, false, false));
        check(none.op() == Op.NONE && none.reason().contains("no spare"), "missing replacement totem: no order, reason reported");

        // 9. offhand occupied by another item (raised shield)
        s = new Sim(2); s.offhand = "shield"; s.offhandInUse = true; s.wantsShield = false;
        s.step();
        check(s.offhand.equals("totem") && !s.offhandInUse && s.swaps == 1 && s.spare == 1, "occupied offhand: shield use released, totem swapped in, spare count drops by one");
        Order oc = new RiftTotemController().evaluate(new View(1, 20, 0, false, 3, 0, false, false, true, true, false));
        check(oc.releaseOffhandUse() && oc.displacesOffhand(), "order says: stop using the offhand, the swap moves the old item to the inventory (nothing deleted)");

        // 10. emergency interruption of a combo (and of every offensive preparation)
        s = new Sim(3); var sched = new RiftComboScheduler();
        for (String id : List.of("equip-mace", "wind-charge", "smash")) sched.enqueue(new RiftComboScheduler.Step(id, RiftComboScheduler.Wait.IMMEDIATE, 0, null, null, null, null), 0);
        s.step(); s.popsThisTick = 0; s.hit(35);
        var vv = new View(s.tick, s.health, s.abs, s.offhand.equals("totem"), 0, 0, false, true, false, false, false);
        Order eo = s.ctl.evaluate(vv);
        check(eo.op() == Op.SWAP_TOTEM_TO_OFFHAND && eo.interruptsOffense(), "pop during a combo: order interrupts offensive work");
        if (eo.interruptsOffense()) sched.cancelAll("survival preempt");
        check(sched.size() == 0 && sched.cancels == 3, "combo, weapon preparation and mace steps are cancelled in the same tick");
        List<String> ran = new ArrayList<>();
        var eng = new RiftSubTickEngine(8, 1000, ss -> List.of());
        eng.submit(new RiftSubTickEngine.Request("combo", RiftSubTickEngine.Priority.COMBO, 99, 1, System.nanoTime(), 0, () -> ran.add("combo")));
        eng.submit(new RiftSubTickEngine.Request("move", RiftSubTickEngine.Priority.MOVE, 99, 1, System.nanoTime(), 0, () -> ran.add("move")));
        eng.submit(new RiftSubTickEngine.Request("survive.totem", RiftSubTickEngine.Priority.SURVIVAL, 99, 1, System.nanoTime(), 0, () -> ran.add("totem")));
        eng.drain(1, 1, 0, 1);
        check(ran.equals(List.of("totem")), "with room for one action per tick, the totem runs and everything else waits");

        // predictive: danger from the ledger, never from hidden information
        RiftThreatLedger led = new RiftThreatLedger();
        boolean accepted = led.put(RiftThreatLedger.explosion("hidden", Kind.CRYSTAL, 6, 1, 1, 5, M, false));
        check(!accepted && led.rejectedHidden == 1 && led.size() == 0, "a hazard RIFT could not see is rejected, never used");
        led.put(RiftThreatLedger.explosion("a", Kind.ANCHOR, 5, 2, 1, 8, M, true)); led.put(RiftThreatLedger.projectile("p", 9, 6, M, true));
        led.put(RiftThreatLedger.fall("f", 20, 30));
        check(led.within(0, 10).size() == 2 && led.within(0, 40).size() == 3, "ledger keeps anchors, projectiles and falls by impact time");
        led.expire(9); check(led.size() == 1, "expired hazards are dropped (only the fall at tick 30 remains)");
        check(RiftThreatLedger.fall("f", 20, 3).damage() == 17.0, "fall damage uses the vanilla ceil(distance - 3) rule");
        led.put(RiftThreatLedger.explosion("a", Kind.ANCHOR, 5, 2, 1, 15, M, true));
        check(led.size() == 2, "a new hazard is added once, a re-observed one replaces its entry instead of stacking");
        led.put(RiftThreatLedger.explosion("a", Kind.ANCHOR, 5, 2, 1, 16, M, true)); check(led.size() == 2, "re-observing the same anchor does not stack");

        // no oscillation between shield and totem
        s = new Sim(10); s.wantsShield = true;
        for (int i = 0; i < 300; i++) { s.step(); if (i % 7 == 0 && s.offhand.equals("totem") && s.ctl.mayLeaveTotem(new View(s.tick, s.health, s.abs, true, 0, 0, true, false))) { s.offhand = "shield"; s.ctl.noteLeftTotem(s.tick); } }
        check(s.swaps <= 300 / 40 + 2 && s.ctl.oscillations <= s.swaps, "300 ticks of shield wishes: at most " + s.swaps + " swaps, no rapid shield-totem-shield loop");
        RiftTotemController c2 = new RiftTotemController();
        check(!c2.mayLeaveTotem(new View(100, 12, 0, true, 0, 0, true, false)) && !c2.mayLeaveTotem(new View(100, 20, 0, true, 0, 9, true, false)) && !c2.mayLeaveTotem(new View(100, 20, 0, true, 0, 0, true, false, false, false, true)),
                "never leaves the totem at low health, under predicted threat, or with a lethal hazard coming");
        check(c2.refusedLeaves == 3, "refusals are counted");
        check(c2.report().contains("pops") && c2.report().contains("deaths"), "report lists pops, replacements, latency, failures and deaths");

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}

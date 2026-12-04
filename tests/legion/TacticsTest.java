import dev.legion.*;
import dev.legion.LegionTactics.*;
import dev.legion.Roster.SoldierClass;
import java.util.*;

public class TacticsTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }
    static Enemy rift(boolean expl, boolean aerial) { return new Enemy(1, 0, 0, 0, 1.0, expl, aerial, true); }
    public static void main(String[] a) {
        Set<Duty> duties = new HashSet<>();
        for (SoldierClass c : SoldierClass.values()) for (int id = 0; id < 10; id++) duties.add(LegionTactics.duty(c, false, id));
        duties.add(LegionTactics.duty(SoldierClass.INFANTRY, true, 0));
        check(duties.size() == Duty.values().length, "all eight duties are produced");
        // pressure from many directions
        Set<Integer> octants = new HashSet<>();
        for (int id = 0; id < 24; id++) octants.add((int) (LegionTactics.slotAngleDeg(id) / 45));
        check(octants.size() == 8, "24 soldiers cover all 8 bearings around the enemy");
        // spreading against explosives: ring wider and neighbours not packed
        check(LegionTactics.ringRadius(Duty.VANGUARD, true) > LegionTactics.ringRadius(Duty.VANGUARD, false), "melee spreads outward when RIFT holds an explosive");
        check(LegionTactics.ringRadius(Duty.ARCHER, false) >= 10 && LegionTactics.ringRadius(Duty.CRYSTAL, false) >= 6, "ranged and explosive duties keep distance");
        double minGap = 99; List<double[]> p = new ArrayList<>();
        for (int id = 0; id < 8; id++) { double an = Math.toRadians(LegionTactics.slotAngleDeg(id)), r = LegionTactics.ringRadius(Duty.VANGUARD, true);
            p.add(new double[]{Math.cos(an) * r, Math.sin(an) * r}); }
        for (int i = 0; i < p.size(); i++) for (int j = i + 1; j < p.size(); j++) minGap = Math.min(minGap, Math.hypot(p.get(i)[0] - p.get(j)[0], p.get(i)[1] - p.get(j)[1]));
        check(minGap > 1.5, "8 soldiers around an explosive RIFT are not stacked (min gap " + String.format("%.2f", minGap) + ")");
        // retreat / regroup with hysteresis
        check(LegionTactics.shouldRetreat(0.3, false) && !LegionTactics.shouldRetreat(0.5, false), "retreat only below 35 percent");
        check(LegionTactics.shouldRetreat(0.5, true) && !LegionTactics.shouldRetreat(0.75, true), "no flip-flop: stay retreating until 70 percent");
        Order o = LegionTactics.order(Duty.VANGUARD, 3, 3, 0, rift(false, false), 0.2, false, 40, 40);
        check(o.mode() == Mode.RETREAT && Math.hypot(o.x(), o.z()) > 10, "hurt soldier runs away from RIFT");
        Order g = LegionTactics.order(Duty.VANGUARD, 3, 30, 0, rift(false, false), 0.2, true, 40, 40);
        check(g.mode() == Mode.REGROUP && g.x() == 40, "hurt soldier far away regroups at the rally point");
        // anti-rift
        check(LegionTactics.order(Duty.VANGUARD, 3, 10, 0, rift(true, false), 1.0, false, 0, 0).mode() == Mode.RUSH, "melee rushes to interrupt an explosive setup");
        check(LegionTactics.order(Duty.TANK, 4, 10, 0, rift(false, true), 1.0, false, 0, 0).mode() == Mode.RUSH, "melee punishes a failed aerial attack");
        check(LegionTactics.order(Duty.ARCHER, 3, 10, 0, rift(true, true), 1.0, false, 0, 0).mode() == Mode.RING, "archer keeps ranged distance, never rushes");
        check(LegionTactics.order(Duty.VANGUARD, 3, 2.0, 0, rift(false, false), 1.0, false, 0, 0).mode() == Mode.ATTACK, "in range -> hand control to the vanilla melee goal");
        Enemy e = new Enemy(1, 0, 0, 0, 1.0, false, false, false);
        Order f = LegionTactics.order(Duty.ASSASSIN, 2, 10, 0, e, 1.0, false, 0, 0);
        check(f.mode() == Mode.FLANK, "assassin approaches via a flank point");
        // target assignment
        List<Integer> ids = new ArrayList<>(); for (int i = 0; i < 20; i++) ids.add(i);
        Enemy weak = new Enemy(7, 5, 5, 0, 0.3, false, false, false), strong = new Enemy(8, 6, 6, 0, 1.0, false, false, false);
        Map<Integer, Integer> m = LegionTactics.assignTargets(List.of(strong, weak), ids, 0, 0);
        long onWeak = m.values().stream().filter(v -> v == 7).count(), onStrong = m.values().stream().filter(v -> v == 8).count();
        check(m.size() == 20 && onWeak == 12 && onStrong == 8, "weak enemy focused (12) but not everyone (8 on the other)");
        check(LegionTactics.assignTargets(List.of(weak), ids, 0, 0).values().stream().allMatch(v -> v == 7), "single enemy -> everyone targets it");
        check(LegionTactics.assignTargets(List.of(), ids, 0, 0).isEmpty(), "no enemies -> no orders");
        double[] sp = LegionTactics.supportSpot(10, 0, 0, 0);
        check(Math.abs(sp[0] - 12.5) < 1e-9 && Math.abs(sp[1]) < 1e-9, "support stands behind the injured ally, away from the enemy");
        double[] sp0 = LegionTactics.supportSpot(3, 3, 3, 3);
        check(!Double.isNaN(sp0[0]) && !Double.isNaN(sp0[1]), "support spot is safe when ally overlaps enemy");
        // coordination
        Enemy facingMe = new Enemy(1, 0, 0, 90.0, 1.0, false, false, true);   // yaw 90 faces -x; soldier at -x is in front
        Order atk = new Order(Mode.ATTACK, 0, 0);
        check(LegionTactics.coordinate(Duty.ASSASSIN, atk, facingMe, -2, 0, 0).mode() == Mode.FLANK, "assassin alone in front of RIFT waits at a flank point");
        check(LegionTactics.coordinate(Duty.ASSASSIN, atk, facingMe, 2, 0, 0).mode() == Mode.ATTACK, "assassin behind RIFT strikes");
        check(LegionTactics.coordinate(Duty.ASSASSIN, atk, facingMe, -2, 0, 2).mode() == Mode.ATTACK, "assassin with two allies already on RIFT strikes");
        check(LegionTactics.coordinate(Duty.VANGUARD, atk, facingMe, -2, 0, 0).mode() == Mode.ATTACK, "vanguard always starts the fight");
        check(LegionTactics.coordinate(Duty.ASSASSIN, new Order(Mode.RUSH, 0, 0), facingMe, -2, 0, 0).mode() == Mode.RUSH, "a rush is never held back");
        Order hold = LegionTactics.coordinate(Duty.ASSASSIN, atk, facingMe, -2, 0, 0);
        check(Math.hypot(hold.x(), hold.z()) > 4.0 && hold.x() > 0, "hold point is behind RIFT, outside his reach");
        System.out.println(fails == 0 ? "ALL OK" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}

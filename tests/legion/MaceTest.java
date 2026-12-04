import dev.legion.LegionMace;
import dev.legion.LegionMace.*;

public class MaceTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }
    static In in(boolean tgt, boolean ground, double dist, double vy, boolean los, double hp) { return new In(tgt, ground, dist, vy, 0, los, hp); }
    public static void main(String[] a) {
        var m = new LegionMace(2);
        check(m.step(in(true, true, 2.0, 0, true, 1.0)) == Act.NONE, "too close: no launch");
        check(m.step(in(true, true, 12.0, 0, true, 1.0)) == Act.NONE, "too far: no launch");
        check(m.step(in(true, true, 6.0, 0, false, 1.0)) == Act.NONE, "no line of sight: no launch");
        check(m.step(in(true, true, 6.0, 0, true, 0.2)) == Act.NONE, "badly hurt: no launch");
        check(m.step(in(true, false, 6.0, 0, true, 1.0)) == Act.NONE, "must be on the ground to throw");
        check(m.step(in(true, true, 6.0, 0, true, 1.0)) == Act.THROW_CHARGE && m.charges() == 1, "in range: throws a wind charge and spends one");
        for (int i = 0; i < 4; i++) m.step(in(true, false, 6.0, 0.5, true, 1.0));
        check(m.phase() == Phase.RISE, "still rising while moving up");
        m.step(in(true, false, 6.0, -0.1, true, 1.0));
        check(m.phase() == Phase.DIVE && m.dives == 1, "apex reached: dive begins");
        Act steer = m.step(in(true, false, 5.0, -0.5, true, 1.0));
        check(steer == Act.STEER_TO_TARGET, "diving: steers toward the target");
        m.step(in(true, true, 0.5, 0, true, 1.0)); m.step(in(true, true, 0.5, 0, true, 1.0)); m.step(in(true, true, 0.5, 0, true, 1.0));
        check(m.phase() == Phase.RECOVER, "landing ends the dive");
        for (int i = 0; i < 30; i++) m.step(in(true, true, 6.0, 0, true, 1.0));
        check(m.step(in(true, true, 6.0, 0, true, 1.0)) == Act.NONE, "cooldown prevents an immediate second launch");
        for (int i = 0; i < 200; i++) m.step(in(true, true, 6.0, 0, true, 1.0));
        check(m.charges() == 0, "second launch used the last charge after the cooldown");
        for (int i = 0; i < 300; i++) m.step(in(true, true, 6.0, 0, true, 1.0));
        check(!m.active() && m.throwsDone == 2, "no charges left: never launches again");
        var timeout = new LegionMace(1);
        timeout.step(in(true, true, 6.0, 0, true, 1.0));
        for (int i = 0; i < 60; i++) timeout.step(in(true, false, 6.0, 1.0, true, 1.0));
        check(timeout.phase() != Phase.RISE, "a rise that never peaks is cut off");
        System.out.println(fails == 0 ? "ALL OK" : fails + " FAILED"); if (fails > 0) System.exit(1);
    }
}

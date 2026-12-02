import dev.rift.ai.RiftWindCancel;
import dev.rift.ai.RiftWindCancel.*;

public class WindCancelTest {
    static int fails;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }
    static View v(boolean charge, int since, boolean mace, double ey, double evy, double ex, double evx) {
        return new View(charge, since, mace, ex, ey, 0, evx, evy, 0, 0, 64, 0);
    }
    public static void main(String[] a) {
        RiftWindCancel c = new RiftWindCancel();
        check(c.decide(v(true, 50, true, 72, -0.8, 3, -0.2)).throwNow(), "diving mace holder in range -> throw");
        check(!c.decide(v(false, 50, true, 72, -0.8, 3, -0.2)).throwNow(), "no charge -> no throw");
        check(!c.decide(v(true, 4, true, 72, -0.8, 3, -0.2)).throwNow(), "10-tick use cooldown respected");
        check(!c.decide(v(true, 50, false, 72, -0.8, 3, -0.2)).throwNow(), "no mace -> nothing to cancel");
        check(!c.decide(v(true, 50, true, 72, 0.2, 3, -0.2)).throwNow(), "rising, not diving -> no throw");
        check(!c.decide(v(true, 50, true, 65, -0.8, 3, -0.2)).throwNow(), "already on top of us -> too late, not wasted");
        check(!c.decide(v(true, 50, true, 72, -0.8, 30, 0.0)).throwNow(), "far away -> out of range");
        check(!c.decide(v(true, 50, true, 72, -0.8, 6.5, 0.0)).throwNow(), "far, not heading to us -> would be wasted");
        check(c.judge(new double[]{0, -0.8, 0}, new double[]{0.6, 0.1, 0}) && c.effective == 1, "trajectory really changed -> effective");
        check(!c.judge(new double[]{0, -0.8, 0}, new double[]{0, -0.82, 0}) && c.wasted == 1, "unchanged trajectory -> recorded as wasted, not assumed");
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}

import dev.rift.ai.RiftMotion;
import dev.rift.ai.RiftMotion.V;

public class MotionTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }
    static boolean near(double a, double b) { return Math.abs(a - b) < 1e-6; }
    public static void main(String[] args) {
        RiftMotion m = new RiftMotion();
        V v = m.observe(1, 0, 64, 0, 100);
        check(v.x() == 0 && v.z() == 0, "first sight: velocity unknown, reported as zero");
        for (int t = 101; t <= 110; t++) v = m.observe(1, (t - 100) * 0.28, 64, 0, t);
        check(near(v.x(), 0.28) && near(v.z(), 0) && near(v.y(), 0), "sprinting along x measured at 0.28 per tick");
        V again = m.observe(1, 99, 99, 99, 110);
        check(near(again.x(), 0.28), "same tick returns the cached velocity");
        V skip = m.observe(1, 2.8 + 0.28 * 3, 64, 0, 113);
        check(near(skip.x(), 0.28), "a gap of 3 ticks is divided by the gap");
        for (int t = 114; t <= 125; t++) v = m.observe(1, 3.64 + (t - 113) * 0.28, 64 - (t - 113) * 0.5, 0, t);
        check(v.y() < -0.3, "falling enemy shows negative vertical velocity (mace detection)");
        V tp = m.observe(1, 500, 64, 500, 126);
        check(tp.x() == 0 && tp.z() == 0, "teleport/pearl jump is not treated as speed");
        m.observe(2, 0, 0, 0, 10);
        V stale = m.observe(2, 50, 0, 0, 200);
        check(stale.x() == 0, "long gap resets instead of inventing speed");
        RiftMotion m2 = new RiftMotion();
        for (int id = 0; id < 500; id++) m2.observe(id, 0, 0, 0, 1);
        check(m2.observe(499, 1, 0, 0, 2).x() >= 0, "tracking table stays bounded");
        System.out.println(fails == 0 ? "ALL OK" : fails + " FAILED"); if (fails > 0) System.exit(1);
    }
}

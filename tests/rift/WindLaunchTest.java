import dev.rift.ai.RiftWindLaunch;
import dev.rift.ai.RiftWindLaunch.*;

public class WindLaunchTest {
    static int fails;
    static void check(boolean ok, String name) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) fails++; }
    static Report r(boolean g, double y, double vy, double pv) { return new Report(g, y, vy, pv); }

    public static void main(String[] a) {
        RiftWindLaunch w = new RiftWindLaunch();
        check(w.ready(), "ready at start");
        w.begin(64.0);
        check(w.tick(r(true, 64.0, 0, 0)) == Order.JUMP, "first order is the jump");
        check(w.tick(r(false, 64.3, 0.4, 0)) == Order.NONE, "no throw while still rising low");
        check(w.tick(r(false, 64.9, 0.05, 0.3)) == Order.THROW, "throws near the top of the jump");
        check(w.tick(r(false, 65.0, 0.9, 0.0)) == Order.NONE && w.phase() == Phase.TRACK, "upward velocity gain confirms the burst");
        for (int i = 0; i < 20; i++) w.tick(r(false, 65 + i * 0.5, 0.4, 0.4));
        w.tick(r(false, 75.0, -0.2, 0.0)); w.tick(r(true, 64.0, 0, -0.2)); w.tick(r(true, 64.0, 0, 0));
        check(w.phase() == Phase.IDLE && w.bursts == 1 && w.lastHeight > 9.0, "height measured from the real peak: " + w.lastHeight);
        check(!w.ready(), "cooldown after a success");

        RiftWindLaunch f = new RiftWindLaunch();
        f.begin(10.0); f.tick(r(true, 10, 0, 0)); f.tick(r(false, 10.8, 0.05, 0.3));
        for (int i = 0; i < 6; i++) f.tick(r(false, 10.9, -0.1, -0.1));
        check(f.failures == 1 && f.bursts == 0 && f.phase() == Phase.IDLE, "no burst seen -> recorded as failure, not assumed");

        RiftWindLaunch g = new RiftWindLaunch();
        g.begin(0); g.tick(r(true, 0, 0, 0));
        Order o = g.tick(r(false, 0.2, 0.4, 0));
        check(o == Order.NONE, "never throws before MIN_RISE");

        // w just threw (sinceThrow = 0): a second attempt must wait out the 10-tick use cooldown
        w.begin(64.0); w.tick(r(true, 64, 0, 0));
        check(w.tick(r(false, 64.9, 0.0, 0.3)) == Order.NONE, "10-tick use gap is never bypassed");
        for (int i = 0; i < 10; i++) w.tickCooldown();
        check(w.tick(r(false, 64.9, 0.0, 0.0)) == Order.THROW, "throws once the use gap has passed");

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}

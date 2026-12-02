import dev.rift.ai.RiftAerial;
import dev.rift.ai.RiftAerial.*;

public class ChainTest {
    static int fails;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }
    static Input in(double sy, double fall, double ey) { return new Input(0, sy, 0, 0, -0.5, 0, 0, ey, 0, 0, 0, 0, false, false, fall, true, true); }

    // drive straight into FALL/STRIKE by using an airborne start high above a target directly below
    static RiftAerial strike(boolean hit, boolean safe, double health) {
        RiftAerial a = new RiftAerial();
        a.setChainSafe(safe, health);
        a.step(new Input(8, 30, 0, 0, -0.1, 0, 0, 20, 0, 0, 0, 0, false, false, 0, true, true));          // IDLE -> GLIDE
        a.step(new Input(1, 30, 0, 0, -0.1, 0, 0, 20, 0, 0, 0, 0, false, false, 0, true, true));          // GLIDE -> FALL over the target
        a.step(new Input(1, 22.5, 0, 0, -0.8, 0, 0, 20, 0, 0, 0, 0, false, false, 9, true, true));        // FALL -> STRIKE in reach
        if (a.phase() == Phase.STRIKE) { a.confirmSmash(hit); a.step(in(22.5, 9, 20)); a.step(in(22.5, 9, 20)); }
        return a;
    }

    public static void main(String[] x) {
        RiftAerial h = strike(true, true, 20);
        check(h.smashes == 1 && h.chain == 1, "confirmed hit + safe -> chains (chain=" + h.chain + ")");
        RiftAerial m = strike(false, true, 20);
        check(m.smashes == 0 && m.missedSmashes == 1 && m.chain == 0, "miss is recorded as a miss and does not chain");
        RiftAerial u = strike(true, false, 20);
        check(u.chain == 0, "unsafe -> no chain even after a hit");
        RiftAerial l = strike(true, true, 8);
        check(l.chain == 0, "low health -> no chain");
        // smash value guard
        RiftAerial g = new RiftAerial();
        g.setChainSafe(true, 3.0);
        g.step(new Input(8, 30, 0, 0, -0.1, 0, 0, 20, 0, 0, 0, 0, false, false, 0, true, true));
        g.step(new Input(1, 30, 0, 0, -0.1, 0, 0, 20, 0, 0, 0, 0, false, false, 0, true, true));
        g.step(new Input(4, 28, 0, 0, -0.8, 0, 0, 20, 0, 0, 0, 0, false, false, 40, true, true));
        check(g.abortedUnsafe == 1, "dive whose miss would cost too much health is aborted, not attempted");
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}

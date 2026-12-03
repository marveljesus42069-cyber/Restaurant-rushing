import dev.rift.ai.RiftWebBreak;

public class WebBreakTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }
    public static void main(String[] a) {
        int sword = RiftWebBreak.ticksToBreak(RiftWebBreak.SWORD_WEB_SPEED, RiftWebBreak.COBWEB_HARDNESS, true, true, false);
        check(sword == 8, "sword breaks a cobweb in 8 ticks on the ground (got " + sword + ")");
        int air = RiftWebBreak.ticksToBreak(RiftWebBreak.SWORD_WEB_SPEED, RiftWebBreak.COBWEB_HARDNESS, true, false, false);
        check(air == 40, "airborne is five times slower (got " + air + ")");
        int hand = RiftWebBreak.ticksToBreak(RiftWebBreak.BARE_HAND_SPEED, RiftWebBreak.COBWEB_HARDNESS, false, true, false);
        check(hand > 100, "bare hand is far slower (got " + hand + ")");
        var m = new RiftWebBreak.Miner(); double p = RiftWebBreak.progressPerTick(15, 4, true, true, false);
        int t = 0; boolean done = false; while (!done && t < 100) { t++; done = m.tick(7L, p); }
        check(done && t == 8, "miner finishes on tick 8");
        m.tick(1L, p); m.tick(1L, p); m.tick(2L, p);
        check(Math.abs(m.progress() - p) < 1e-9, "switching to another block restarts the progress");
        System.out.println(fails == 0 ? "ALL OK" : fails + " FAILED"); if (fails > 0) System.exit(1);
    }
}

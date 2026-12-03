import dev.rift.ai.RiftTrace;

public class TraceTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }
    public static void main(String[] a) {
        RiftTrace.clear();
        for (int i = 0; i < 100; i++) RiftTrace.add(i, "event " + i);
        check(RiftTrace.size() == RiftTrace.CAPACITY, "buffer is bounded");
        String d = RiftTrace.dump(3);
        check(d.contains("event 99") && d.contains("event 97") && !d.contains("event 96"), "dump returns the newest lines");
        check(Math.abs(RiftTrace.angleOff(350, 10) - 20) < 1e-9 && Math.abs(RiftTrace.angleOff(0, 180) - 180) < 1e-9 && RiftTrace.angleOff(90, 90) == 0, "angle difference wraps correctly");
        System.out.println(fails == 0 ? "ALL OK" : fails + " FAILED"); if (fails > 0) System.exit(1);
    }
}

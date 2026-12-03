import dev.rift.ai.RiftSwapPlanner;
import dev.rift.ai.RiftSwapPlanner.*;

public class SmashTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }
    static Situation sit(double fall, boolean falling, double ticksSince) {
        return new Situation(false, fall, falling, 2.5, 20, 2, 20, ticksSince, false, true, true);
    }
    public static void main(String[] a) {
        check(RiftSwapPlanner.SMASH_IGNORES_COOLDOWN, "free smash is on by default");
        Choice dive = RiftSwapPlanner.choose(sit(10, true, 5));
        check(dive != null && dive.pick() == Pick.MACE, "falling 10 blocks right after another hit: smash is allowed (no mace cooldown while falling)");
        check(dive != null && dive.expectedDamage() > 15, "that smash still includes the full fall bonus (" + (dive == null ? "null" : String.format("%.1f", dive.expectedDamage())) + ")");
        Choice ground = RiftSwapPlanner.choose(sit(0, false, 5));
        check(ground == null, "on the ground 5 ticks after a hit nothing may swing (cooldown still applies)");
        Choice sword = RiftSwapPlanner.choose(sit(0, false, 12));
        check(sword != null && sword.pick() == Pick.SWORD, "on the ground the faster sword is ready first (attribute swap)");
        Choice breach = RiftSwapPlanner.choose(sit(0, false, 40));
        check(breach != null && breach.pick() != null, "on the ground with everything recovered something hits");
        Choice shortFall = RiftSwapPlanner.choose(sit(1.0, true, 5));
        check(shortFall == null, "a fall under the smash minimum gets no cooldown exception");
        System.out.println(fails == 0 ? "ALL OK" : fails + " FAILED"); if (fails > 0) System.exit(1);
    }
}

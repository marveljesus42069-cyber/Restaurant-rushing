import dev.rift.ai.RiftCrowd;
import dev.rift.ai.RiftCrowd.Foe;
import java.util.*;

public class CrowdTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }
    public static void main(String[] a) {
        check(RiftCrowd.pick(List.of(new Foe(1, 3, 1.0, true), new Foe(2, 3.5, 0.2, true)), 1) == 2, "nearly dead foe in reach beats a full-health one even when current");
        check(RiftCrowd.pick(List.of(new Foe(1, 3, 0.8, true), new Foe(2, 3.4, 0.7, true)), 1) == 1, "sticks with the current target when the difference is small");
        check(RiftCrowd.pick(List.of(new Foe(1, 2, 1.0, true), new Foe(2, 7, 0.9, false)), 2) == 1, "close attacker beats a far idle one");
        check(RiftCrowd.pick(List.of(new Foe(1, 20, 0.1, true)), 5) == 5, "nobody in range keeps the current target");
        check(RiftCrowd.pick(List.of(), 9) == 9, "no foes keeps the current target");
        check(RiftCrowd.pressure(List.of(new Foe(1, 2, 1, true), new Foe(2, 3.9, 1, true), new Foe(3, 6, 1, true))) == 2, "pressure counts foes within 4 blocks");
        System.out.println(fails == 0 ? "ALL OK" : fails + " FAILED"); if (fails > 0) System.exit(1);
    }
}

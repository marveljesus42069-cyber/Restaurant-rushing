import dev.rift.ai.RiftSwapPlanner;
import dev.rift.ai.RiftSwapPlanner.*;

public class SwapPlannerTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }

    static Situation s(boolean block, double fall, boolean falling, double reach, double armor, double since, boolean stun, boolean axe, boolean mace) {
        return new Situation(block, fall, falling, reach, armor, 8.0, 20, since, stun, axe, mace);
    }
    static Pick pick(Situation x) { var c = RiftSwapPlanner.choose(x); return c == null ? null : c.pick(); }

    public static void main(String[] a) {
        check(pick(s(false, 8, true, 2.5, 20, 100, false, true, true)) == Pick.MACE, "falling 8 blocks, unblocked -> mace smash");
        check(pick(s(true, 0, false, 2.5, 20, 100, false, true, true)) == Pick.AXE, "target shielding on the ground -> axe");
        check(RiftSwapPlanner.expected(Pick.SWORD, s(true, 0, false, 2.5, 20, 100, false, true, true)) == 0.0, "sword into a shield is worth nothing");
        check(pick(s(true, 8, true, 2.5, 20, 100, false, true, true)) == Pick.AXE, "shield + falling -> axe first (stun slam opener)");

        // stun slam finisher: axe just hit (1 tick ago), shield down, still falling -> mace allowed despite low cooldown
        var stun = s(false, 8, true, 2.5, 20, 1, true, true, true);
        check(pick(stun) == Pick.MACE, "stun slam window: mace smash right after the axe hit");
        var noStun = s(false, 8, true, 2.5, 20, 1, false, true, true);
        check((pick(noStun) == Pick.MACE) == RiftSwapPlanner.SMASH_IGNORES_COOLDOWN, "no stun window: a falling smash follows the free-smash rule (on by default)");
        var grounded = s(false, 0, false, 2.5, 20, 1, false, true, true);
        check(pick(grounded) != Pick.MACE, "on the ground the mace is NOT allowed on a recovering cooldown");
        check(pick(s(false, 0.5, false, 2.5, 20, 1, true, true, true)) != Pick.MACE, "stun window needs a real smash (fall distance), not a free hit");

        // attribute swap: mace just hit, sword cooldown is shorter
        Pick p = pick(s(false, 0, false, 2.5, 20, 12, false, true, true));
        check(p == Pick.SWORD, "grounded, 12 ticks after a mace hit -> sword is the ready item");
        check(pick(s(false, 0, false, 2.5, 20, 3, false, true, true)) == null, "3 ticks after any hit nothing is ready -> no swing");

        // breach
        double breach = RiftSwapPlanner.expected(Pick.MACE, s(false, 0, false, 2.5, 25, 100, false, true, true));
        double plainRaw = dev.rift.ai.RiftCombatMath.afterArmor(RiftSwapPlanner.MACE_DMG, 25, 8);
        check(breach > plainRaw, "breach mace deals more than the same mace without breach vs heavy armor");

        check(pick(s(false, 0, false, 4.0, 20, 100, false, true, true)) == null, "at 4.0 without a spear nothing reaches");

        // availability
        check(pick(s(true, 8, true, 2.5, 20, 100, false, false, true)) != Pick.AXE, "no axe in the kit -> never picks it");
        var c = RiftSwapPlanner.choose(stun);
        check(c != null && c.why().contains("stun slam"), "reason is reported for stun slam");

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}

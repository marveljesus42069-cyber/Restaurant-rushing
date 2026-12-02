import dev.rift.ai.*;
import dev.rift.ai.RiftSwitchGovernor.Verdict;
import dev.rift.ai.RiftWeaponAuthority.Weapon;

public class SwitchGovernorTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }

    public static void main(String[] a) {
        var g = new RiftSwitchGovernor();
        check(g.check(Weapon.SWORD, Weapon.SWORD, 0, 10) == Verdict.SAME, "same weapon is a no-op");
        check(g.check(Weapon.SWORD, Weapon.AXE, 1, 10) == Verdict.ALLOW, "free switch allowed");

        g.lock(Weapon.BOW, RiftWeaponAuthority.COMBO, 20, 100);
        check(g.check(Weapon.BOW, Weapon.SWORD, RiftWeaponAuthority.TACTIC, 105) == Verdict.LOCKED, "tactic cannot interrupt a bow draw");
        check(g.check(Weapon.BOW, Weapon.MACE, RiftWeaponAuthority.COMBO, 105) == Verdict.LOCKED, "equal-priority combo cannot interrupt either");
        check(g.check(Weapon.BOW, Weapon.GOLDEN_APPLE, RiftWeaponAuthority.SURVIVAL, 105) == Verdict.ALLOW, "survival preempts a combo lock");
        check(g.check(Weapon.BOW, Weapon.SWORD, 1, 121) == Verdict.ALLOW, "lock expires");
        check(g.check(Weapon.SWORD, Weapon.AXE, 1, 105) == Verdict.ALLOW, "lock only protects the locked weapon");

        g.lock(Weapon.CROSSBOW, RiftWeaponAuthority.SURVIVAL, 10, 200);
        g.lock(Weapon.CROSSBOW, RiftWeaponAuthority.TACTIC, 50, 201);
        check(g.check(Weapon.CROSSBOW, Weapon.SWORD, RiftWeaponAuthority.SURVIVAL, 205) == Verdict.LOCKED, "a weaker lock cannot replace a stronger one; nothing preempts survival lock at equal priority");
        g.unlock(Weapon.CROSSBOW);
        check(!g.isLocked(206), "unlock clears");

        var r = new RiftSwitchGovernor();
        r.commit(Weapon.SWORD, Weapon.AXE, 300);
        check(r.check(Weapon.AXE, Weapon.MACE, 1, 300) == Verdict.RATE_LIMITED, "second switch in same tick is rate limited");
        check(r.check(Weapon.AXE, Weapon.MACE, 1, 301) == Verdict.ALLOW, "next tick is fine");
        check(r.check(Weapon.AXE, Weapon.SWORD, RiftWeaponAuthority.SURVIVAL, 300) == Verdict.ALLOW, "survival ignores the rate limit");

        var t = new RiftSwitchGovernor();
        t.commit(null, Weapon.SWORD, 0);
        check(t.switches == 0, "initial equip does not count as a switch");
        t.commit(Weapon.SWORD, Weapon.AXE, 10);
        t.commit(Weapon.AXE, Weapon.SWORD, 12);
        check(t.switches == 2 && t.wastedSwitches == 1, "A->B->A inside the window is counted as wasted");
        t.commit(Weapon.SWORD, Weapon.MACE, 40);
        t.commit(Weapon.MACE, Weapon.SWORD, 60);
        check(t.wastedSwitches == 1, "slow return is not thrash");

        var k = new RiftSwitchGovernor();
        k.lock(Weapon.BOW, RiftWeaponAuthority.COMBO, 50, 0);
        k.commit(Weapon.BOW, Weapon.GOLDEN_APPLE, 5);
        check(!k.isLocked(6), "lock is released once the protected weapon is really left");

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}

import dev.rift.ai.RiftCrystalCombo;
import dev.rift.ai.RiftCrystalCombo.*;

public class CrystalComboTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }

    static Report r(boolean obsHand, boolean cryHand, boolean base, boolean placeable, boolean cry, boolean reach,
                    boolean space, double dEnemy, double dSelf) {
        return new Report(obsHand, cryHand, base, placeable, cry, reach, space, dEnemy, dSelf, 20, 20, true, true);
    }

    public static void main(String[] a) {
        // gate
        var c = new RiftCrystalCombo(10, 10);
        check(c.mayStart(r(false, false, false, true, false, false, true, 18, 4)), "good trade starts");
        check(!c.mayStart(r(false, false, false, true, false, false, true, 6, 12)), "bad trade refused");
        check(!c.mayStart(r(false, false, false, true, false, false, true, 30, 19)), "never starts a blast that leaves us at the floor");
        check(!c.mayStart(r(false, false, false, true, false, false, false, 18, 4)), "no room for the crystal refused");
        check(!c.mayStart(r(false, false, false, false, false, false, true, 18, 4)), "unplaceable base refused");
        check(!new RiftCrystalCombo(0, 10).mayStart(r(false, false, false, true, false, false, true, 18, 4)), "no obsidian and no base refused");
        check(new RiftCrystalCombo(0, 10).mayStart(r(false, false, true, true, false, false, true, 18, 4)), "existing obsidian base needs no supply");
        check(!new RiftCrystalCombo(10, 0).mayStart(r(false, false, true, true, false, false, true, 18, 4)), "no crystals refused");

        // full happy path, driven only by reported world state
        c = new RiftCrystalCombo(10, 10);
        c.begin();
        check(c.tick(r(false, false, false, true, false, false, true, 18, 4)) == Order.EQUIP_OBSIDIAN, "step 1: equip obsidian");
        check(c.tick(r(true, false, false, true, false, false, true, 18, 4)) == Order.PLACE_OBSIDIAN, "step 2: place obsidian");
        check(c.obsidian() == 10, "obsidian not spent until the world shows the block");
        check(c.tick(r(true, false, true, true, false, false, true, 18, 4)) == Order.EQUIP_CRYSTAL, "base confirmed -> equip crystal");
        check(c.obsidian() == 9, "obsidian spent once the base is confirmed");
        check(c.tick(r(false, true, true, true, false, false, true, 18, 4)) == Order.PLACE_CRYSTAL, "place crystal");
        check(c.tick(r(false, true, true, true, true, false, true, 18, 4)) == Order.NONE && c.phase() == Phase.DETONATE, "crystal confirmed, out of reach -> wait");
        check(c.tick(r(false, true, true, true, true, true, true, 18, 4)) == Order.HIT_CRYSTAL, "in reach -> hit");
        check(c.crystals() == 10, "crystal not spent until the blast is confirmed");
        check(c.tick(r(false, true, true, true, false, false, true, 18, 4)) == Order.RESTORE_WEAPON, "crystal gone -> done");
        check(c.crystals() == 9 && c.blasts == 1 && !c.active(), "supply spent on confirmed blast only");

        // aborts
        c = new RiftCrystalCombo(10, 10); c.begin();
        for (int i = 0; i < 20 && c.active(); i++) c.tick(r(false, false, false, true, false, false, true, 18, 4));
        check(!c.active() && c.aborts == 1 && c.obsidian() == 10, "base never confirmed -> times out, nothing spent");

        c = new RiftCrystalCombo(10, 10); c.begin();
        c.tick(r(true, false, true, true, false, false, true, 18, 4));
        c.tick(r(false, true, true, true, false, false, true, 5, 15));
        check(!c.active(), "trade turns bad before placing crystal -> aborts");

        c = new RiftCrystalCombo(10, 10); c.begin();
        c.tick(r(true, false, true, true, false, false, true, 18, 4));
        c.tick(r(false, true, true, true, true, false, true, 18, 4));
        check(c.tick(r(false, true, true, true, true, true, true, 2, 17)) == Order.RESTORE_WEAPON && !c.active(), "danger rises before the hit -> refuses to detonate");

        c = new RiftCrystalCombo(10, 10); c.begin();
        c.tick(r(true, false, true, true, false, false, true, 18, 4));
        c.tick(r(false, true, true, true, true, false, true, 18, 4));
        for (int i = 0; i < 15 && c.active(); i++) c.tick(r(false, true, true, true, true, false, true, 18, 4));
        check(!c.active() && c.blasts == 0 && c.crystals() == 10, "never gets in reach -> gives up, no blast counted, nothing spent");

        c = new RiftCrystalCombo(10, 10); c.begin(); c.abort();
        check(!c.mayStart(r(false, false, true, true, false, false, true, 18, 4)), "cooldown after abort");
        for (int i = 0; i < 40; i++) c.tickCooldown();
        check(c.mayStart(r(false, false, true, true, false, false, true, 18, 4)), "cooldown expires");

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}

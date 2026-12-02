import dev.rift.ai.*;

public class UpgradeTest {
    static int fails = 0, passes = 0;
    static void check(boolean ok, String name) { if (ok) passes++; else { fails++; System.out.println("FAIL: " + name); } }

    static RiftCrit.State crit(boolean ground, double fall, boolean sprint, double charge, int ttf, boolean reach, double dist, int hurt, boolean above) {
        return new RiftCrit.State(ground, fall, -0.2, sprint, false, false, false, false, charge, ttf, reach, dist, hurt, above);
    }
    static RiftXbowCart.Report rep(boolean xin, boolean xch, boolean fin, boolean fire, boolean cart, boolean gone, boolean alive, boolean near, boolean using, double hp, boolean fired) {
        return new RiftXbowCart.Report(xin, xch, fin, fire, cart, gone, alive, near, using, hp, fired);
    }

    public static void main(String[] a) {
        // ---- crit ----
        check(RiftCrit.vanillaCrit(crit(false, 0.5, false, 1.0, 0, true, 3, 0, false)), "falling, not sprinting, charged = crit");
        check(!RiftCrit.vanillaCrit(crit(false, 0.5, true, 1.0, 0, true, 3, 0, false)), "sprinting blocks crit");
        check(!RiftCrit.vanillaCrit(crit(true, 0.5, false, 1.0, 0, true, 3, 0, false)), "on ground = no crit");
        check(!RiftCrit.vanillaCrit(crit(false, 0.0, false, 1.0, 0, true, 3, 0, false)), "rising (no fall distance) = no crit");
        check(!RiftCrit.vanillaCrit(crit(false, 0.5, false, 0.85, 0, true, 3, 0, false)), "uncharged = no crit");
        check(RiftCrit.decide(crit(false, 0.5, false, 1.0, 0, true, 3, 0, false)).action() == RiftCrit.Action.ATTACK, "attack at crit window");
        check(RiftCrit.decide(crit(false, 0.5, true, 0.95, 1, true, 3, 0, false)).action() == RiftCrit.Action.DROP_SPRINT, "drop sprint mid-air");
        check(RiftCrit.decide(crit(true, 0, false, 0.4, 0, false, 5, 10, false)).action() == RiftCrit.Action.JUMP, "jump reset on fresh hit");
        check(RiftCrit.decide(crit(true, 0, false, 0.4, 0, false, 5, 10, true)).action() == RiftCrit.Action.NONE, "no jump reset under mace threat");
        check(RiftCrit.decide(crit(true, 0, false, 0.5, 6, true, 3.0, 0, false)).action() == RiftCrit.Action.JUMP, "crit jump timed to cooldown");
        check(RiftCrit.decide(crit(true, 0, false, 1.0, 0, true, 3.0, 0, false)).action() == RiftCrit.Action.NONE, "fully charged on ground: no wasted jump");
        check(Math.abs(RiftCrit.critDamage(6.0) - 9.0) < 1e-9, "crit x1.5");
        int up = RiftCrit.ticksUntilFalling(0.42);
        check(up >= 5 && up <= 8, "vanilla jump apex tick " + up);

        check(RiftCrit.ticksToFullCharge(0, 1.6) == 12 && RiftCrit.ticksToFullCharge(11, 1.6) == 1 && RiftCrit.ticksToFullCharge(30, 1.6) == 0, "ticks to 0.9 charge (sword)");
        // ---- item use ----
        check(RiftItemUse.crossbowChargeTicks(0) == 25 && RiftItemUse.crossbowChargeTicks(3) == 10 && RiftItemUse.crossbowChargeTicks(9) == 0, "crossbow charge by Quick Charge");
        RiftItemUse u = new RiftItemUse(); u.begin(RiftItemUse.Kind.CROSSBOW_LOAD, 3);
        check(u.tick(true) == RiftItemUse.Status.IN_PROGRESS && u.tick(true) == RiftItemUse.Status.IN_PROGRESS && u.tick(true) == RiftItemUse.Status.READY, "load ready only after required ticks");
        u.begin(RiftItemUse.Kind.CROSSBOW_LOAD, 5); u.tick(true);
        check(u.tick(false) == RiftItemUse.Status.INTERRUPTED, "dropping the item interrupts the load");

        // ---- Xbow Cart happy path ----
        RiftXbowCart x = new RiftXbowCart(); x.start(0, false);
        int t = 0; boolean charged = false;
        // load phase: needs 25 ticks of use, only then reports charged
        for (; t < 40 && !charged; t++) { x.tick(rep(true, false, false, false, false, false, true, true, true, 20, false)); if (x.loadProgress() >= 1.0) charged = true; }
        check(charged && t >= 25, "loading takes real use ticks (" + t + ")");
        check(x.tick(rep(true, true, false, false, false, false, true, true, true, 20, false)) == RiftXbowCart.Order.EQUIP_FLINT, "charged crossbow -> equip flint");
        check(x.tick(rep(false, true, true, false, false, false, true, true, false, 20, false)) == RiftXbowCart.Order.LIGHT_FIRE, "flint in hand -> light");
        check(x.tick(rep(false, true, true, true, false, false, true, true, false, 20, false)) == RiftXbowCart.Order.PLACE_CART, "fire lit -> place cart");
        check(x.tick(rep(false, true, false, true, true, false, true, true, false, 20, false)) == RiftXbowCart.Order.EQUIP_CROSSBOW, "cart placed -> crossbow");
        check(x.tick(rep(true, true, false, true, true, false, true, true, false, 20, false)) == RiftXbowCart.Order.FIRE_CROSSBOW, "crossbow ready -> fire");
        x.tick(rep(true, true, false, true, true, false, true, true, false, 20, true));
        check(x.phase() == RiftXbowCart.Phase.CONFIRM, "arrow fired -> confirm");
        x.tick(rep(true, false, false, true, false, true, true, true, false, 20, true));
        check(x.hits() == 1 && !x.active(), "cart gone = hit counted");

        // ---- Xbow Cart failure paths ----
        RiftXbowCart y = new RiftXbowCart(); y.start(0, true);
        y.tick(rep(true, true, false, false, false, false, true, true, false, 20, false));       // -> equip flint
        y.tick(rep(false, true, true, false, false, false, true, true, false, 20, false));       // -> light
        y.tick(rep(false, true, true, true, false, false, true, true, false, 20, false));        // -> place cart
        check(y.tick(rep(false, true, true, false, false, false, true, true, false, 20, false)) == RiftXbowCart.Order.CLEANUP && y.aborts() == 1, "fire out before cart = abort");
        RiftXbowCart z = new RiftXbowCart(); z.start(0, true);
        check(z.tick(rep(true, true, false, false, false, false, true, true, false, 4.0, false)) == RiftXbowCart.Order.CLEANUP, "low health aborts");
        RiftXbowCart w = new RiftXbowCart(); w.start(0, false);
        w.tick(rep(true, false, false, false, false, false, true, true, true, 20, false));
        check(w.tick(rep(true, false, false, false, false, false, true, true, false, 20, false)) == RiftXbowCart.Order.CLEANUP, "loading interrupted = abort");
        RiftXbowCart m = new RiftXbowCart(); m.start(0, true);
        for (int i = 0; i < 4; i++) m.tick(rep(true, true, true, true, true, false, true, true, false, 20, false));
        // walk to confirm then never see cart gone
        RiftXbowCart q = new RiftXbowCart(); q.start(0, true);
        q.tick(rep(true, true, false, false, false, false, true, true, false, 20, false));
        q.tick(rep(false, true, true, false, false, false, true, true, false, 20, false));
        q.tick(rep(false, true, true, true, false, false, true, true, false, 20, false));
        q.tick(rep(false, true, false, true, true, false, true, true, false, 20, false));
        q.tick(rep(true, true, false, true, true, false, true, true, false, 20, false));
        q.tick(rep(true, true, false, true, true, false, true, true, false, 20, true));
        for (int i = 0; i < 40; i++) q.tick(rep(true, false, false, true, true, false, true, true, false, 20, true));
        check(q.misses() == 1 && q.hits() == 0, "cart never exploded = miss counted");

        // ---- Cobweb ----
        RiftCobweb c = new RiftCobweb(2);
        RiftCobweb.Report ok = new RiftCobweb.Report(false, false, false, false, 4.0, true, true, true);
        check(c.want(ok) == RiftCobweb.Purpose.CART_HOLD, "web the cart lane when a cart is planned");
        check(c.want(new RiftCobweb.Report(false, false, true, false, 4.0, true, true, true)) == RiftCobweb.Purpose.NONE, "never web while RIFT is in a web");
        check(c.want(new RiftCobweb.Report(false, false, false, true, 4.0, true, true, true)) == RiftCobweb.Purpose.NONE, "target already webbed");
        check(c.want(new RiftCobweb.Report(false, false, false, false, 9.0, true, true, true)) == RiftCobweb.Purpose.NONE, "out of placement reach");
        check(c.want(new RiftCobweb.Report(false, false, false, false, 4.0, false, true, true)) == RiftCobweb.Purpose.NONE, "no free block");
        c.begin(RiftCobweb.Purpose.CART_HOLD);
        check(c.tick(ok) == RiftCobweb.Order.EQUIP_COBWEB, "equip first");
        check(c.tick(new RiftCobweb.Report(true, false, false, false, 4.0, true, true, true)) == RiftCobweb.Order.PLACE_ON_RAIL, "place");
        check(c.supply() == 2, "supply unchanged until confirmed");
        check(c.tick(new RiftCobweb.Report(true, true, false, false, 4.0, true, true, true)) == RiftCobweb.Order.RESTORE_WEAPON && c.supply() == 1, "confirmed web costs one");
        check(c.want(ok) == RiftCobweb.Purpose.NONE, "cooldown after placing");
        RiftCobweb empty = new RiftCobweb(0);
        check(empty.want(ok) == RiftCobweb.Purpose.NONE, "no supply, no web");
        RiftCobweb f = new RiftCobweb(1); f.begin(RiftCobweb.Purpose.MELEE_SLOW);
        RiftCobweb.Report noWeb = new RiftCobweb.Report(true, false, false, false, 4.0, true, false, true);
        RiftCobweb.Order last = RiftCobweb.Order.NONE;
        for (int i = 0; i < 8 && f.placing(); i++) last = f.tick(noWeb);
        check(!f.placing() && f.supply() == 1 && last == RiftCobweb.Order.RESTORE_WEAPON, "failed placements never burn supply");

        System.out.println("UpgradeTest: " + passes + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}

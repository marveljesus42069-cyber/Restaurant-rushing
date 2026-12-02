import dev.rift.ai.RiftSupplies;
import dev.rift.ai.RiftSupplies.Item;

public class SuppliesTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }
    public static void main(String[] a) {
        var s = new RiftSupplies();
        check(s.count(Item.WIND_CHARGE) == 128 && s.count(Item.TNT_MINECART) == 19 && RiftSupplies.DEFAULT_TOTEMS == 14 && RiftSupplies.DEFAULT_GLOWSTONE == 128 && RiftSupplies.DEFAULT_PEARLS == 64, "default supplies are finite and fixed");
        for (int i = 0; i < 128; i++) check(s.spend(Item.WIND_CHARGE), "spend wind charge " + (i + 1));
        check(!s.has(Item.WIND_CHARGE) && !s.spend(Item.WIND_CHARGE), "cannot spend below zero");
        check(s.refused == 1 && s.spent == 128, "refusals and spends are counted");
        check(s.count(Item.TNT_MINECART) == 19, "other supplies untouched");
        s.set(Item.TNT_MINECART, -5);
        check(s.count(Item.TNT_MINECART) == 0, "negative clamps to zero");
        s.reset();
        check(s.count(Item.WIND_CHARGE) == 128 && s.spent == 0, "reset restores identical supply");
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}

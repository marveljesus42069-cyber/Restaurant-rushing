package dev.rift.ai;

/**
 * Cobweb use planner (pure Java). Finite supply, placement confirmed from block state, never webs RIFT's own feet.
 * A web is only worth placing when it slows the opponent into something RIFT is about to do (Xbow Cart, mace slam, melee string).
 */
public final class RiftCobweb {
    public enum Purpose { CART_HOLD, MELEE_SLOW, NONE }
    public enum Order { NONE, EQUIP_COBWEB, PLACE_AT_TARGET, PLACE_ON_RAIL, RESTORE_WEAPON }
    public record Report(boolean cobwebInHand, boolean webAtTarget, boolean selfInWeb, boolean targetInWeb,
                         double distanceToTarget, boolean placeSpaceFree, boolean cartPlanned, boolean targetMoving) {}

    public static final double PLACE_REACH = 4.5, MIN_SELF_DISTANCE = 1.5;
    public static final int COOLDOWN = 60, MAX_PLACE_TICKS = 6;
    private int supply, cooldown, placeTicks, placed, confirmed;
    private boolean placing;
    private Purpose purpose = Purpose.NONE;

    public RiftCobweb(int supply) { this.supply = Math.max(0, supply); }
    public int supply() { return supply; }
    public int placed() { return placed; }
    public int confirmed() { return confirmed; }
    public boolean placing() { return placing; }
    public void refill(int n) { supply = Math.max(0, n); }
    public void tickCooldown() { if (cooldown > 0) cooldown--; }

    /** Should a web be started at all? Pure rule. */
    public Purpose want(Report r) {
        if (supply <= 0 || cooldown > 0 || placing || r.selfInWeb() || r.targetInWeb()) return Purpose.NONE;
        if (r.distanceToTarget() > PLACE_REACH + 1.0 || r.distanceToTarget() < MIN_SELF_DISTANCE || !r.placeSpaceFree()) return Purpose.NONE;
        if (r.cartPlanned()) return Purpose.CART_HOLD;
        if (r.targetMoving() && r.distanceToTarget() > 2.5) return Purpose.MELEE_SLOW;
        return Purpose.NONE;
    }

    public void begin(Purpose p) { purpose = p; placing = true; placeTicks = 0; }

    /** One order per tick while placing. Supply drops only when the world confirms a web, never on the attempt. */
    public Order tick(Report r) {
        if (!placing) return Order.NONE;
        if (++placeTicks > MAX_PLACE_TICKS || r.selfInWeb()) { finish(false); return Order.RESTORE_WEAPON; }
        if (!r.cobwebInHand()) return Order.EQUIP_COBWEB;
        if (r.webAtTarget()) { supply--; confirmed++; finish(true); return Order.RESTORE_WEAPON; }
        placed++;
        return purpose == Purpose.CART_HOLD ? Order.PLACE_ON_RAIL : Order.PLACE_AT_TARGET;
    }

    private void finish(boolean ok) { placing = false; cooldown = ok ? COOLDOWN : COOLDOWN / 2; purpose = Purpose.NONE; }
}

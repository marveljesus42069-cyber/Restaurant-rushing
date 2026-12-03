package dev.rift.ai;

/**
 * Xbow Cart state machine (pure Java). Order mirrors the real technique so no step is skipped:
 * load crossbow (real use ticks, stays charged) -> Flint and Steel the fire block -> rail + TNT minecart
 * -> back to the crossbow -> fire through the flame -> confirm the cart actually blew.
 * Every step advances ONLY on a world report. Failures abort and clean up.
 */
public final class RiftXbowCart {
    public enum Phase { IDLE, LOAD, EQUIP_FLINT, LIGHT, PLACE_CART, EQUIP_XBOW, FIRE, CONFIRM, DONE, ABORTED }
    public enum Order { NONE, USE_CROSSBOW, EQUIP_FLINT, LIGHT_FIRE, PLACE_CART, EQUIP_CROSSBOW, FIRE_CROSSBOW, CLEANUP }

    /** What the world saw this tick. */
    public record Report(boolean crossbowInHand, boolean crossbowCharged, boolean flintInHand, boolean fireLit,
                         boolean cartPlaced, boolean cartGone, boolean targetAlive, boolean targetNearRail,
                         boolean stillUsingItem, double health, boolean arrowFired) {}

    public static final int TIMEOUT = 100, LOW_HEALTH = 6, CONFIRM_TICKS = 30;
    private Phase phase = Phase.IDLE;
    private final RiftItemUse load = new RiftItemUse();
    private int phaseTicks, totalTicks, quickCharge;
    private int hits, misses, aborts;
    private boolean crossbowAlreadyCharged;

    public Phase phase() { return phase; }
    public int hits() { return hits; }
    public int misses() { return misses; }
    public int aborts() { return aborts; }
    public double loadProgress() { return load.progress(); }
    public boolean active() { return phase != Phase.IDLE && phase != Phase.DONE && phase != Phase.ABORTED; }

    public void start(int quickChargeLevel, boolean preCharged) {
        quickCharge = quickChargeLevel; crossbowAlreadyCharged = preCharged;
        phase = Phase.LOAD; phaseTicks = 0; totalTicks = 0; load.reset();
    }

    private void go(Phase p) { phase = p; phaseTicks = 0; }
    private Phase abortedIn = Phase.IDLE; private int abortedAtTick;
    private Order abort() { aborts++; abortedIn = phase; abortedAtTick = totalTicks; go(Phase.ABORTED); return Order.CLEANUP; }
    /** Where the last run was aborted, for the flight recorder (IDLE if it never aborted). */
    public Phase abortedIn() { return abortedIn; }
    public int abortedAtTick() { return abortedAtTick; }

    /** One call per bot tick. Returns the single real-world order for this tick. */
    public Order tick(Report r) {
        if (!active()) return Order.NONE;
        totalTicks++; phaseTicks++;
        if (!r.targetAlive() && phase != Phase.CONFIRM) return abort();
        if (r.health() <= LOW_HEALTH && phase != Phase.CONFIRM) return abort();
        if (totalTicks > TIMEOUT) { if (phase == Phase.CONFIRM) misses++; return abort(); }
        switch (phase) {
            case LOAD -> {
                if (crossbowAlreadyCharged || r.crossbowCharged()) { go(Phase.EQUIP_FLINT); return Order.EQUIP_FLINT; }
                if (!r.crossbowInHand()) return Order.EQUIP_CROSSBOW;
                if (load.status() == RiftItemUse.Status.IDLE) { load.begin(RiftItemUse.Kind.CROSSBOW_LOAD, RiftItemUse.crossbowChargeTicks(quickCharge)); return Order.USE_CROSSBOW; }
                RiftItemUse.Status s = load.tick(r.stillUsingItem());
                if (s == RiftItemUse.Status.INTERRUPTED) return abort();
                return Order.USE_CROSSBOW;     // keep holding use until the world reports it charged
            }
            case EQUIP_FLINT -> { if (r.flintInHand()) { go(Phase.LIGHT); return Order.LIGHT_FIRE; } return Order.EQUIP_FLINT; }
            case LIGHT -> {
                if (r.fireLit()) { go(Phase.PLACE_CART); return Order.PLACE_CART; }
                if (phaseTicks > 8) return abort();
                return Order.LIGHT_FIRE;
            }
            case PLACE_CART -> {
                if (!r.fireLit()) return abort();         // fire went out: the arrow would not ignite
                if (r.cartPlaced()) { go(Phase.EQUIP_XBOW); return Order.EQUIP_CROSSBOW; }
                if (phaseTicks > 8) return abort();
                return Order.PLACE_CART;
            }
            case EQUIP_XBOW -> {
                if (!r.fireLit() || !r.cartPlaced()) return abort();
                if (r.crossbowInHand() && r.crossbowCharged()) { go(Phase.FIRE); return Order.FIRE_CROSSBOW; }
                if (r.crossbowInHand() && !r.crossbowCharged()) return abort();   // lost the load
                return Order.EQUIP_CROSSBOW;
            }
            case FIRE -> {
                if (!r.targetNearRail()) return abort();
                if (r.arrowFired()) { go(Phase.CONFIRM); return Order.NONE; }
                if (phaseTicks > 6) return abort();
                return Order.FIRE_CROSSBOW;
            }
            case CONFIRM -> {
                if (r.cartGone()) { hits++; go(Phase.DONE); return Order.CLEANUP; }
                if (phaseTicks > CONFIRM_TICKS) { misses++; go(Phase.DONE); return Order.CLEANUP; }
                return Order.NONE;
            }
            default -> { return Order.NONE; }
        }
    }
}

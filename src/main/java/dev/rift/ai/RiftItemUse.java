package dev.rift.ai;

/**
 * Real item-use timing shared by Xbow Cart, cobwebs and Flint and Steel (pure Java).
 * The world side reports what actually happened (is the item still being used, is the crossbow charged);
 * this class only counts ticks and decides ready / waiting / interrupted. Nothing is assumed finished.
 */
public final class RiftItemUse {
    public enum Kind { CROSSBOW_LOAD, INSTANT }
    public enum Status { IDLE, IN_PROGRESS, READY, INTERRUPTED }

    private Kind kind = Kind.INSTANT;
    private Status status = Status.IDLE;
    private int required, elapsed;

    /** Vanilla crossbow charge time in ticks: 25 - 5 per Quick Charge level, floor 0. */
    public static int crossbowChargeTicks(int quickCharge) { return Math.max(0, 25 - 5 * Math.max(0, quickCharge)); }

    public void begin(Kind kind, int requiredTicks) {
        this.kind = kind; this.required = Math.max(0, requiredTicks); this.elapsed = 0;
        this.status = required == 0 ? Status.READY : Status.IN_PROGRESS;
    }

    /** @param stillUsing the world reports the entity is still using the item (hand state intact) */
    public Status tick(boolean stillUsing) {
        if (status != Status.IN_PROGRESS) return status;
        if (!stillUsing) { status = Status.INTERRUPTED; return status; }
        if (++elapsed >= required) status = Status.READY;
        return status;
    }

    public Status status() { return status; }
    public Kind kind() { return kind; }
    public int elapsed() { return elapsed; }
    public int required() { return required; }
    public double progress() { return required == 0 ? 1.0 : Math.min(1.0, elapsed / (double) required); }
    public void reset() { status = Status.IDLE; elapsed = 0; required = 0; }
}

package dev.rift.ai;

/**
 * Wind Charge cancel (pure Java): when a mace holder is diving at us (or has been launched and is coming down), throw a real
 * Wind Charge at where they will be so the wind burst can disturb their fall. Whether it worked is judged ONLY from the
 * velocity the world reports afterwards; an unchanged trajectory is a recorded failure. Respects the 10-tick use cooldown.
 */
public final class RiftWindCancel {
    public record View(boolean haveCharge, int sinceThrow, boolean enemyHasMace,
                       double ex, double ey, double ez, double evx, double evy, double evz,
                       double sx, double sy, double sz) {}
    public record Decision(boolean throwNow, double ax, double ay, double az, String reason) {}

    public static final int MIN_USE_GAP = 10, LEAD_TICKS = 3;
    public static final double MAX_RANGE = 12.0, MIN_FALL_SPEED = 0.3, MIN_HEIGHT_ABOVE = 2.0, MIN_EFFECT = 0.3;
    public int attempts, effective, wasted;

    private static Decision no(String why) { return new Decision(false, 0, 0, 0, why); }

    public Decision decide(View v) {
        if (!v.haveCharge()) return no("no Wind Charge left");
        if (v.sinceThrow() < MIN_USE_GAP) return no("use cooldown");
        if (!v.enemyHasMace()) return no("no mace to cancel");
        if (v.evy() > -MIN_FALL_SPEED) return no("not diving");
        double above = v.ey() - v.sy();
        if (above < MIN_HEIGHT_ABOVE) return no("too late: already on top of us");
        double ax = v.ex() + v.evx() * LEAD_TICKS, ay = v.ey() + v.evy() * LEAD_TICKS, az = v.ez() + v.evz() * LEAD_TICKS;
        double d = Math.sqrt((ax - v.sx()) * (ax - v.sx()) + (ay - v.sy()) * (ay - v.sy()) + (az - v.sz()) * (az - v.sz()));
        if (d > MAX_RANGE) return no("out of range");
        double hdNow = Math.hypot(v.ex() - v.sx(), v.ez() - v.sz());
        double hdFlight = Math.hypot(v.evx(), v.evz());
        if (hdNow > 6.0 && hdFlight < 0.05) return no("not coming at us: would be wasted");
        return new Decision(true, ax, ay, az, "diving mace holder in range");
    }

    /** Judge the result from the enemy velocity before the throw and a few ticks after. */
    public boolean judge(double[] before, double[] after) {
        attempts++;
        double dv = Math.sqrt(Math.pow(after[0] - before[0], 2) + Math.pow(after[1] - before[1], 2) + Math.pow(after[2] - before[2], 2));
        boolean ok = dv >= MIN_EFFECT;
        if (ok) effective++; else wasted++;
        return ok;
    }
}

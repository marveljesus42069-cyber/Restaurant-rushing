package dev.rift.ai;

/**
 * Breaking a cobweb the way a player does (pure): mining takes real time from the vanilla formula
 * progress per tick = toolSpeed / hardness / 30 (right tool) or / 100 (wrong tool), x0.2 when airborne, x0.2 in water.
 * A sword mines cobweb at speed 15, cobweb hardness is 4.0, so a netherite sword needs 8 ticks on the ground.
 */
public final class RiftWebBreak {
    private RiftWebBreak() {}
    public static final double COBWEB_HARDNESS = 4.0, SWORD_WEB_SPEED = 15.0, BARE_HAND_SPEED = 1.0;

    public static double progressPerTick(double toolSpeed, double hardness, boolean rightTool, boolean onGround, boolean inWater) {
        double p = toolSpeed / hardness / (rightTool ? 30.0 : 100.0);
        if (!onGround) p *= 0.2;
        if (inWater) p *= 0.2;
        return p;
    }

    public static int ticksToBreak(double toolSpeed, double hardness, boolean rightTool, boolean onGround, boolean inWater) {
        double p = progressPerTick(toolSpeed, hardness, rightTool, onGround, inWater);
        return p <= 0 ? Integer.MAX_VALUE : (int) Math.ceil(1.0 / p - 1e-9);
    }

    /** Tracks mining progress on one block; progress resets if the player looks away / the block changes. */
    public static final class Miner {
        private double progress; private long blockKey = Long.MIN_VALUE;
        /** @return true on the tick the block breaks. */
        public boolean tick(long key, double perTick) {
            if (key != blockKey) { blockKey = key; progress = 0; }
            progress += perTick;
            if (progress >= 1.0 - 1e-9) { progress = 0; blockKey = Long.MIN_VALUE; return true; }
            return false;
        }
        public void reset() { progress = 0; blockKey = Long.MIN_VALUE; }
        public double progress() { return progress; }
    }
}

package dev.rift.ai;

/**
 * CART decisions (pure Java): which cart method to use for the situation, and cart DEFENSE (predict an incoming cart,
 * decide whether to leave the blast zone, interrupt the setup, use cover, keep totems).
 *
 * The two methods are the existing real-mechanic paths in the bot: INSTA (Flame bow: draw, release, flame arrow hits the
 * cart on the rail) and XBOW (crossbow loaded, flint and steel, cart placed, ignition, shot). This class only chooses.
 *
 * ASSUMED (unverified in game): TNT minecart explosion power = 4 + up to 1.5 * min(5, sqrt(speed)), used here as an upper
 * bound; damage radius = 2 * power. Replace after measuring.
 */
public final class RiftCartPlan {
    private RiftCartPlan() {}

    public enum Method { INSTA_BOW, XBOW_FLINT, NONE }

    public record Resources(boolean flameBow, boolean arrows, boolean crossbowLoaded, boolean crossbowAmmo,
                            boolean flintAndSteel, boolean tntMinecart, int rails) {}

    public record Situation(double distance, boolean lineOfSight, boolean enemyApproaching, boolean enemyMovingFast,
                            boolean enemyRanged, double secondsToSetup, Resources r) {}

    public record Choice(Method method, String why) {}

    public static final double BASE_POWER = 4.0, MAX_EXTRA = 7.5;

    public static Choice choose(Situation s) {
        Resources r = s.r();
        boolean insta = r.flameBow() && r.arrows() && r.tntMinecart() && r.rails() >= 1;
        boolean xbow = (r.crossbowLoaded() || r.crossbowAmmo()) && r.flintAndSteel() && r.tntMinecart() && r.rails() >= 1;
        if (!s.lineOfSight() || s.distance() < 8 || s.distance() > 28) return new Choice(Method.NONE, "no line of sight or wrong range");
        if (!insta && !xbow) return new Choice(Method.NONE, "resources missing");
        if (insta && !xbow) return new Choice(Method.INSTA_BOW, "only the bow path has its resources");
        if (xbow && !insta) return new Choice(Method.XBOW_FLINT, "only the crossbow path has its resources");
        // both possible: the bow needs a draw but no extra placement steps; the crossbow can be pre-loaded and fires instantly
        if (r.crossbowLoaded() && (s.enemyApproaching() || s.enemyMovingFast()))
            return new Choice(Method.XBOW_FLINT, "preloaded crossbow fires at once against a closing/fast target");
        if (s.enemyRanged() && s.secondsToSetup() > 2.5)
            return new Choice(Method.INSTA_BOW, "fewer setup steps while under ranged pressure");
        return new Choice(Method.INSTA_BOW, "default: bow path, fewest placed items");
    }

    // ---- defense ------------------------------------------------------------------------------
    public static double explosionPower(double cartSpeed) {
        double v = Math.min(5.0, Math.sqrt(Math.max(0, cartSpeed)));
        return BASE_POWER + Math.min(MAX_EXTRA, 1.5 * v);   // upper bound on vanilla's random extra
    }

    public static double damageRadius(double cartSpeed) { return 2.0 * explosionPower(cartSpeed); }

    /** An incoming cart threat: where it is, how fast, and whether it is already ignited. */
    public record Threat(double distanceToUs, double cartSpeed, boolean ignited, double fuseTicksLeft, boolean coverBetween) {}

    public enum Defense { IGNORE, ESCAPE_BLAST_ZONE, USE_COVER, INTERRUPT_SETUP, PRESERVE_TOTEM_ESCAPE }

    public record Advice(Defense action, double wantedDistance, String why) {}

    /** @param canReachEnemyBeforeBlast the enemy setup can be disrupted by melee before ignition completes. */
    public static Advice defend(Threat t, boolean totemInOffhand, boolean spareTotem, double health, boolean canReachEnemyBeforeBlast) {
        double radius = damageRadius(t.cartSpeed());
        if (t.distanceToUs() > radius + 2.0 && !t.ignited()) {
            if (canReachEnemyBeforeBlast) return new Advice(Defense.INTERRUPT_SETUP, 0, "setup in progress and in melee reach: break it up");
            return new Advice(Defense.IGNORE, 0, "outside the blast radius");
        }
        if (t.coverBetween() && t.distanceToUs() > 3.0)
            return new Advice(Defense.USE_COVER, radius, "solid block between us and the cart absorbs part of the blast");
        boolean cannotSurvive = health <= 8 && !totemInOffhand;
        if (cannotSurvive && spareTotem) return new Advice(Defense.PRESERVE_TOTEM_ESCAPE, radius + 2.0, "low health: re-arm the totem and leave the zone");
        return new Advice(Defense.ESCAPE_BLAST_ZONE, radius + 2.0, "leave the blast radius before the fuse ends");
    }
}

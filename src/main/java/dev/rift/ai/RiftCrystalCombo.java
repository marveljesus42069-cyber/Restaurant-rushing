package dev.rift.ai;

/**
 * Crystal PvP state machine (pure Java). One order per tick: place Obsidian, place an End Crystal on it, hit the crystal.
 * Every step is confirmed from what the world REPORTS next tick (block is obsidian, crystal entity exists, crystal gone).
 * Supplies are spent only on confirmation. Nothing here applies damage or spawns anything; the blast is the vanilla
 * crystal explosion caused by really hitting a really placed crystal.
 */
public final class RiftCrystalCombo {
    public enum Phase { IDLE, BASE, CRYSTAL, DETONATE }
    public enum Order { NONE, EQUIP_OBSIDIAN, PLACE_OBSIDIAN, EQUIP_CRYSTAL, PLACE_CRYSTAL, HIT_CRYSTAL, RESTORE_WEAPON }

    /** What the world says right now. Damage figures are ESTIMATES made by the caller with RiftCombatMath. */
    public record Report(boolean obsidianInHand, boolean crystalInHand, boolean baseSolid, boolean basePlaceable,
                         boolean crystalPresent, boolean crystalInReach, boolean spaceForCrystal,
                         double dmgToEnemy, double dmgToSelf, double enemyHealth, double selfHealth,
                         boolean enemyHasTotem, boolean selfHasTotem) {}

    public static final int COOLDOWN_OK = 0, COOLDOWN_FAIL = 16, MAX_STEP_TICKS = 8, MAX_HIT_WAIT = 10;
    /** Never start a blast that would leave us at or below this much health (without relying on a totem). */
    public static final double SELF_FLOOR = 2.0;

    private int obsidian, crystals;
    private Phase phase = Phase.IDLE;
    private int stepTicks, cooldown;
    private boolean placeOrdered;
    public int blasts, aborts, baseConfirmed, crystalConfirmed;

    public RiftCrystalCombo(int obsidian, int crystals) { refill(obsidian, crystals); }
    public void refill(int o, int c) { obsidian = Math.max(0, o); crystals = Math.max(0, c); }
    public int obsidian() { return obsidian; }
    public int crystals() { return crystals; }
    public Phase phase() { return phase; }
    /** Cheap pre-check so the expensive base search only runs when a combo could really start. */
    public boolean ready() { return phase == Phase.IDLE && cooldown <= 0 && crystals > 0; }
    public boolean active() { return phase != Phase.IDLE; }
    public void tickCooldown() { if (cooldown > 0) cooldown--; }

    /** Is the blast worth it, and safe enough, at all? Pure rule used before starting and again before the hit. */
    public boolean worthIt(Report r) {
        if (r.dmgToSelf() >= r.selfHealth() - SELF_FLOOR) return false;
        return RiftCombatMath.tradeValue(r.dmgToEnemy(), r.dmgToSelf(), r.enemyHealth(), r.selfHealth(),
                r.enemyHasTotem(), r.selfHasTotem()) > 0;
    }

    public boolean mayStart(Report r) {
        if (phase != Phase.IDLE || cooldown > 0 || crystals <= 0) return false;
        if (!r.baseSolid() && (obsidian <= 0 || !r.basePlaceable())) return false;
        return r.spaceForCrystal() && worthIt(r);
    }

    public void begin() { phase = Phase.BASE; stepTicks = 0; placeOrdered = false; }

    public void abort() { finish(false); }

    public Order tick(Report r) {
        if (phase == Phase.IDLE) return Order.NONE;
        if (++stepTicks > (phase == Phase.DETONATE ? MAX_HIT_WAIT : MAX_STEP_TICKS)) { finish(false); return Order.RESTORE_WEAPON; }
        switch (phase) {
            case BASE -> {
                if (r.baseSolid()) { baseConfirmed++; if (placeOrdered && obsidian > 0) obsidian--; placeOrdered = false; phase = Phase.CRYSTAL; stepTicks = 0; return tick(r); }
                if (obsidian <= 0 || !r.basePlaceable()) { finish(false); return Order.RESTORE_WEAPON; }
                if (!r.obsidianInHand()) return Order.EQUIP_OBSIDIAN;
                placeOrdered = true;
                return Order.PLACE_OBSIDIAN;
            }
            case CRYSTAL -> {
                if (r.crystalPresent()) { crystalConfirmed++; phase = Phase.DETONATE; stepTicks = 0; return tick(r); }
                if (!r.baseSolid() || !r.spaceForCrystal() || crystals <= 0) { finish(false); return Order.RESTORE_WEAPON; }
                if (!worthIt(r)) { finish(false); return Order.RESTORE_WEAPON; }
                if (!r.crystalInHand()) return Order.EQUIP_CRYSTAL;
                return Order.PLACE_CRYSTAL;
            }
            case DETONATE -> {
                if (!r.crystalPresent()) {            // crystal is gone: the blast happened (or someone else popped it)
                    crystals--; blasts++; finish(true); return Order.RESTORE_WEAPON;
                }
                if (!worthIt(r)) { finish(false); return Order.RESTORE_WEAPON; }
                return r.crystalInReach() ? Order.HIT_CRYSTAL : Order.NONE;
            }
            default -> { return Order.NONE; }
        }
    }

    private void finish(boolean ok) {
        if (!ok) aborts++;
        phase = Phase.IDLE; stepTicks = 0; cooldown = ok ? COOLDOWN_OK : COOLDOWN_FAIL;
    }
}

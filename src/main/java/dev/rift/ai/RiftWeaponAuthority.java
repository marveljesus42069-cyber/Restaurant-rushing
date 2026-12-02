package dev.rift.ai;

/**
 * The one place that decides which weapon RIFT holds.
 * Everything else (style, counter-picks, combos, healing) only REQUESTS a weapon
 * with a priority and a hold time. The bot applies resolve() exactly once per change.
 * Higher priority preempts lower; equal priority replaces; expired requests fall
 * back to the base weapon. Pure Java so it can be tested without Minecraft.
 */
public final class RiftWeaponAuthority {
    public enum Weapon { SWORD, AXE, MACE, BOW, CROSSBOW, FLINT_AND_STEEL, GOLDEN_APPLE, COBWEB, OBSIDIAN, END_CRYSTAL }

    public static final int BASE = 0, TACTIC = 1, COMBO = 2, SURVIVAL = 3;

    private Weapon base = Weapon.SWORD;
    private Weapon requested;
    private int requestedPriority = -1;
    private long expiresAt;

    public void setBase(Weapon weapon) { base = weapon; }
    public Weapon base() { return base; }

    /** @return true if the request is now the active one. */
    public boolean request(Weapon weapon, int priority, int holdTicks, long now) {
        if (requested != null && now < expiresAt && priority < requestedPriority) return false;
        requested = weapon;
        requestedPriority = priority;
        expiresAt = now + Math.max(1, holdTicks);
        return true;
    }

    /** Drop the active request if it asked for this weapon (e.g. healing finished). */
    public void release(Weapon weapon) {
        if (requested == weapon) { requested = null; requestedPriority = -1; }
    }

    public void clear() { requested = null; requestedPriority = -1; }

    public Weapon resolve(long now) {
        if (requested != null && now < expiresAt) return requested;
        requested = null;
        requestedPriority = -1;
        return base;
    }

    public int activePriority(long now) {
        return requested != null && now < expiresAt ? requestedPriority : -1;
    }
}

package dev.rift.ai;

import java.util.EnumMap;

/**
 * Finite consumable counts for items RIFT uses besides totems and glowstone (pure Java).
 * A use only succeeds if a unit is really available; a unit is spent only after the world confirms the use happened.
 * Defaults follow published PvP kits (see docs/KITS.md) and are the same for every fighter; override with
 * -Drift.windcharges / -Drift.carts / -Drift.totems / -Drift.glowstone / -Drift.pearls.
 */
public final class RiftSupplies {
    public enum Item {
        WIND_CHARGE("rift.windcharges", 128), TNT_MINECART("rift.carts", 19), FIREWORK_ROCKET("rift.rockets", 64);
        final String prop; final int def;
        Item(String prop, int def) { this.prop = prop; this.def = def; }
    }

    public static final int DEFAULT_TOTEMS = Math.max(0, Integer.getInteger("rift.totems", 14));
    public static final int DEFAULT_GLOWSTONE = Math.max(0, Integer.getInteger("rift.glowstone", 128));
    public static final int DEFAULT_OBSIDIAN = Math.max(0, Integer.getInteger("rift.obsidian", 192));   // 3 stacks
    public static final int DEFAULT_CRYSTALS = Math.max(0, Integer.getInteger("rift.crystals", 320));   // 5 stacks
    public static final int DEFAULT_PEARLS = Math.max(0, Integer.getInteger("rift.pearls", 64));

    private final EnumMap<Item, Integer> counts = new EnumMap<>(Item.class);
    public int spent, refused;

    public RiftSupplies() { reset(); }

    public static int defaultFor(Item i) { return Math.max(0, Integer.getInteger(i.prop, i.def)); }

    public void reset() { for (Item i : Item.values()) counts.put(i, defaultFor(i)); spent = 0; refused = 0; }

    public int count(Item i) { return counts.get(i); }
    public boolean has(Item i) { return counts.get(i) > 0; }

    /** Spend one unit after a confirmed use. Returns false (and spends nothing) if none is left. */
    public boolean spend(Item i) {
        int c = counts.get(i);
        if (c <= 0) { refused++; return false; }
        counts.put(i, c - 1); spent++;
        return true;
    }

    public void set(Item i, int n) { counts.put(i, Math.max(0, n)); }
}

package dev.rift.ai;

/** RIFT's personality lines (pure). Talk only; it never changes stats. Rate-limited so chat is not spammed. */
public final class RiftVoice {
    public static final String WARM_UP_OVER = "Okay. Warm-up's over.";
    private static final String[] TAUNTS = {"Talk, talk, talk... but you won't beat me.", "That's your best?", "I expected more.", "Try again.", "You're making this too easy."};
    public static final long COOLDOWN_TICKS = 200;
    private long lastTick = -COOLDOWN_TICKS; private boolean warmUpSaid; private int next;

    /** Called when RIFT loses a totem or drops low. Says the warm-up line once per fight, tactics change elsewhere. */
    public String onLosing(long now) {
        if (warmUpSaid) return null;
        warmUpSaid = true; lastTick = now; return WARM_UP_OVER;
    }
    /** Called when RIFT lands a clean hit or the enemy wastes a move. */
    public String onDominating(long now) {
        if (now - lastTick < COOLDOWN_TICKS) return null;
        lastTick = now; return TAUNTS[next++ % TAUNTS.length];
    }
    public void reset() { warmUpSaid = false; lastTick = -COOLDOWN_TICKS; }
}

package dev.rift.ai;

import dev.rift.ai.RiftWeaponAuthority.Weapon;

/**
 * Gate in front of every main-hand change (pure Java). Stops the failure modes the weapon authority alone cannot see:
 * switching away from an item that is mid-draw / mid-load, more than one switch in a tick, and A->B->A thrash.
 * A blocked request is NOT dropped: the authority re-resolves every tick, so it is retried until it passes or expires.
 * Survival (priority 3) may preempt a lock held at a lower priority; nothing may preempt a lock at its own or higher priority.
 */
public final class RiftSwitchGovernor {
    public enum Verdict { ALLOW, SAME, RATE_LIMITED, LOCKED }

    private static final int THRASH_WINDOW = 4;

    private Weapon lockedWeapon;
    private int lockPriority = -1;
    private long lockUntil;

    private long lastSwitchTick = Long.MIN_VALUE / 2;
    private Weapon lastFrom, lastTo;

    public int switches, wastedSwitches, blockedByLock, blockedByRate;

    /** Protect {@code weapon} from being switched away from until {@code now+ticks}, unless a strictly higher priority asks. */
    public void lock(Weapon weapon, int priority, int ticks, long now) {
        if (lockedWeapon != null && now < lockUntil && priority < lockPriority) return;
        lockedWeapon = weapon; lockPriority = priority; lockUntil = now + Math.max(1, ticks);
    }

    public void unlock(Weapon weapon) {
        if (lockedWeapon == weapon) { lockedWeapon = null; lockPriority = -1; }
    }

    public boolean isLocked(long now) { return lockedWeapon != null && now < lockUntil; }

    public Verdict check(Weapon current, Weapon want, int priority, long now) {
        if (want == current) return Verdict.SAME;
        if (isLocked(now) && current == lockedWeapon && priority <= lockPriority) { blockedByLock++; RiftDiagnostics.SWITCHES_BLOCKED_LOCK.incrementAndGet(); return Verdict.LOCKED; }
        // Do not bounce straight back (A->B->A within a few ticks) unless survival asks: the first switch's purpose has not even happened yet.
        if (priority < RiftWeaponAuthority.SURVIVAL && want == lastFrom && current == lastTo && now - lastSwitchTick <= THRASH_WINDOW) {
            blockedByRate++; RiftDiagnostics.SWITCHES_BLOCKED_RATE.incrementAndGet(); return Verdict.RATE_LIMITED;
        }
        if (priority < RiftWeaponAuthority.SURVIVAL && lastSwitchTick == now) { blockedByRate++; RiftDiagnostics.SWITCHES_BLOCKED_RATE.incrementAndGet(); return Verdict.RATE_LIMITED; }
        return Verdict.ALLOW;
    }

    /** Call once the world really changed the held item. */
    public void commit(Weapon from, Weapon to, long now) {
        if (from == null) { lastFrom = null; lastTo = to; lastSwitchTick = now; return; }   // initial equip is not a switch
        switches++; RiftDiagnostics.SWITCHES.incrementAndGet();
        if (lastFrom == to && lastTo == from && now - lastSwitchTick <= THRASH_WINDOW) { wastedSwitches++; RiftDiagnostics.WASTED_SWITCHES.incrementAndGet(); }
        lastFrom = from; lastTo = to; lastSwitchTick = now;
        if (lockedWeapon != null && lockedWeapon != to) { lockedWeapon = null; lockPriority = -1; }
    }

    public void reset() { lockedWeapon = null; lockPriority = -1; lastFrom = lastTo = null; lastSwitchTick = Long.MIN_VALUE / 2; }
}

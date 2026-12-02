package dev.rift.ai;

import java.util.concurrent.atomic.AtomicLong;

/** Shared, thread-safe recorders used by the bot and /rift latency. Only records what really happened. */
public final class RiftDiagnostics {
    private RiftDiagnostics() {}
    public static final RiftLatency LATENCY = new RiftLatency();
    public static final AtomicLong SWITCHES = new AtomicLong(), WASTED_SWITCHES = new AtomicLong(),
            SWITCHES_BLOCKED_LOCK = new AtomicLong(), SWITCHES_BLOCKED_RATE = new AtomicLong();

    public static String switchReport() {
        return String.format("Weapon switches: %d (wasted back-and-forth: %d), blocked by item-use lock: %d, blocked by rate limit: %d",
                SWITCHES.get(), WASTED_SWITCHES.get(), SWITCHES_BLOCKED_LOCK.get(), SWITCHES_BLOCKED_RATE.get());
    }
}

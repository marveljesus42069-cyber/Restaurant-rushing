package dev.rift.ai;

import java.util.HashMap;
import java.util.Map;

/**
 * Observed enemy velocity (pure). Real players move by client packets, so the server's getDeltaMovement() for them is
 * usually zero or stale. This measures velocity per tick from the positions anyone could see, lightly smoothed.
 */
public final class RiftMotion {
    public record V(double x, double y, double z) {
        public double horizontalSqr() { return x * x + z * z; }
    }
    private static final V ZERO = new V(0, 0, 0);
    public static final double TELEPORT_PER_TICK = 4.0, SMOOTH = 0.6;
    public static final int STALE_TICKS = 40, MAX_TRACKED = 64;

    private static final class E { double x, y, z, vx, vy, vz; long tick; boolean has; }
    private final Map<Integer, E> map = new HashMap<>();

    /** Call whenever the entity's position is read. Same-tick calls return the cached value. */
    public V observe(int id, double x, double y, double z, long tick) {
        E e = map.get(id);
        if (e == null || tick - e.tick > STALE_TICKS || tick < e.tick) {
            if (e == null) { if (map.size() >= MAX_TRACKED) map.clear(); e = new E(); map.put(id, e); }
            e.x = x; e.y = y; e.z = z; e.tick = tick; e.vx = e.vy = e.vz = 0; e.has = false;
            return ZERO;
        }
        if (tick == e.tick) return new V(e.vx, e.vy, e.vz);
        double dt = tick - e.tick;
        double rx = (x - e.x) / dt, ry = (y - e.y) / dt, rz = (z - e.z) / dt;
        if (Math.sqrt(rx * rx + ry * ry + rz * rz) > TELEPORT_PER_TICK) { e.vx = e.vy = e.vz = 0; e.has = false; }
        else if (e.has) { e.vx = SMOOTH * rx + (1 - SMOOTH) * e.vx; e.vy = SMOOTH * ry + (1 - SMOOTH) * e.vy; e.vz = SMOOTH * rz + (1 - SMOOTH) * e.vz; }
        else { e.vx = rx; e.vy = ry; e.vz = rz; e.has = true; }
        e.x = x; e.y = y; e.z = z; e.tick = tick;
        return new V(e.vx, e.vy, e.vz);
    }
}

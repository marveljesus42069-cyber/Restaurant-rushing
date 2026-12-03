package dev.rift.ai;

import java.util.ArrayDeque;
import java.util.Deque;

/** Flight recorder (pure): the last N notable events of a fight, shown by /rift latency so problems can be diagnosed without a description. */
public final class RiftTrace {
    public static final int CAPACITY = 60;
    private static final Deque<String> LINES = new ArrayDeque<>();

    public static synchronized void add(long tick, String msg) {
        if (LINES.size() >= CAPACITY) LINES.removeFirst();
        LINES.addLast("t" + tick + " " + msg);
    }
    public static synchronized String dump(int last) {
        StringBuilder sb = new StringBuilder("RIFT trace (newest last):\n");
        int skip = Math.max(0, LINES.size() - last), i = 0;
        for (String s : LINES) { if (i++ >= skip) sb.append(s).append('\n'); }
        return sb.toString();
    }
    public static synchronized int size() { return LINES.size(); }
    public static synchronized void clear() { LINES.clear(); }

    /** Degrees the head is turned away from a wanted bearing, 0..180. */
    public static double angleOff(double headYawDeg, double wantedYawDeg) {
        double d = ((headYawDeg - wantedYawDeg) % 360.0 + 540.0) % 360.0 - 180.0;
        return Math.abs(d);
    }
}

package dev.legion;

import java.util.*;

/** Deployment geometry (pure). Returns x/z offsets from the centre; the Minecraft side must still verify each spot is safe ground. */
public final class Formation {
    private Formation() {}
    public enum Type { CIRCLE, ROWS, DEFENSIVE, RANDOM, SQUAD, SURROUND }
    public static final double MIN_SPACING = 1.5;

    public static double[][] positions(Type type, int n, double radius, long seed) {
        if (n < 1) return new double[0][];
        double[][] out = new double[n][];
        switch (type) {
            case ROWS -> {
                int perRow = Math.max(1, (int) Math.ceil(Math.sqrt(n * 2.0)));
                for (int i = 0; i < n; i++) out[i] = new double[]{(i % perRow - (perRow - 1) / 2.0) * 2.0, (i / perRow) * 2.0};
            }
            case CIRCLE, SURROUND -> rings(out, n, Math.max(radius, 3.0));
            case DEFENSIVE -> {     // tight concentric arcs, front half-circle first
                int placed = 0; double r = Math.max(radius, 3.0);
                while (placed < n) {
                    int cap = Math.max(1, (int) (Math.PI * r / MIN_SPACING));
                    for (int k = 0; k < cap && placed < n; k++) {
                        double a = Math.PI * (k + 0.5) / cap;
                        out[placed++] = new double[]{Math.cos(a) * r, Math.sin(a) * r};
                    }
                    r += 2.0;
                }
            }
            case SQUAD -> {
                int squads = (int) Math.ceil(n / 8.0), cols = (int) Math.ceil(Math.sqrt(squads));
                for (int i = 0; i < n; i++) {
                    int sq = i / 8, m = i % 8;
                    double cx = (sq % cols) * 8.0, cz = (sq / cols) * 8.0;
                    out[i] = new double[]{cx + (m % 3) * MIN_SPACING, cz + (m / 3) * MIN_SPACING};
                }
            }
            case RANDOM -> {
                Random rnd = new Random(seed);
                double r = Math.max(radius, Math.sqrt(n) * MIN_SPACING * 1.2);
                for (int i = 0; i < n; i++) {
                    double[] p = null;
                    for (int tries = 0; tries < 200 && p == null; tries++) {
                        double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * r;
                        double[] c = {Math.cos(a) * d, Math.sin(a) * d};
                        boolean ok = true; for (int j = 0; j < i && ok; j++) if (Math.hypot(c[0] - out[j][0], c[1] - out[j][1]) < MIN_SPACING) ok = false;
                        if (ok) p = c;
                    }
                    if (p == null) { r *= 1.3; p = new double[]{Math.cos(i) * r, Math.sin(i) * r}; }
                    out[i] = p;
                }
            }
        }
        return out;
    }

    private static void rings(double[][] out, int n, double r0) {
        int placed = 0; double r = r0;
        while (placed < n) {
            int cap = Math.max(1, (int) (2 * Math.PI * r / MIN_SPACING));
            int use = Math.min(cap, n - placed);
            for (int k = 0; k < use; k++) { double a = 2 * Math.PI * k / use; out[placed++] = new double[]{Math.cos(a) * r, Math.sin(a) * r}; }
            r += MIN_SPACING + 0.5;
        }
    }

    public static double minPairDistance(double[][] p) {
        double m = Double.MAX_VALUE;
        for (int i = 0; i < p.length; i++) for (int j = i + 1; j < p.length; j++) m = Math.min(m, Math.hypot(p[i][0] - p[j][0], p[i][1] - p[j][1]));
        return m;
    }
}

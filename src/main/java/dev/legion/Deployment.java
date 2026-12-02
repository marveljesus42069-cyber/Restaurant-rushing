package dev.legion;

/** Spawn gating from MEASURED server load. It never assumes a size runs smoothly; unmeasured means a conservative cap. */
public final class Deployment {
    private Deployment() {}
    public static final int UNMEASURED_CAP = 128;
    public record Decision(int allowed, boolean reduced, String message) {}

    /**
     * @param requested     size the player asked for
     * @param avgMspt       measured average milliseconds per server tick (negative = unmeasured)
     * @param msptPerSoldier measured extra mspt per soldier from earlier deployments (negative = unmeasured)
     * @param alreadySpawned soldiers currently alive
     */
    public static Decision decide(int requested, double avgMspt, double msptPerSoldier, int alreadySpawned) {
        if (!Roster.validSize(requested)) return new Decision(0, true, "Army size must be between " + Roster.MIN + " and " + Roster.MAX + ".");
        if (avgMspt < 0 || msptPerSoldier < 0) {
            int cap = Math.min(requested, UNMEASURED_CAP);
            return new Decision(cap, cap < requested, cap < requested
                    ? "No performance data yet: deploying " + cap + " first. Run /legion status, then ask for more once TPS holds."
                    : "Deploying " + cap + " (performance unmeasured; watch TPS).");
        }
        double headroom = 45.0 - avgMspt;   // keep under the 50 ms tick with a safety margin
        int affordable = headroom <= 0 ? 0 : (int) Math.floor(headroom / Math.max(msptPerSoldier, 1e-6)) - alreadySpawned;
        int allowed = Math.max(0, Math.min(requested, affordable));
        if (allowed >= requested) return new Decision(requested, false, "Deploying " + requested + ".");
        return new Decision(allowed, true, "Server cannot safely carry " + requested + " (avg " + String.format("%.1f", avgMspt)
                + " ms/tick). Safe deployment right now: " + allowed + ".");
    }
}

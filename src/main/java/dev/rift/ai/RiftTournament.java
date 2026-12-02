package dev.rift.ai;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;

/**
 * Pure-Java tournament engine (no Minecraft imports, fully unit-testable).
 *
 * Guarantees:
 *  - Every candidate gets exactly {@code trials} challenger trials, each against a FIXED baseline
 *    opponent archetype. Opponents are never candidates, so nobody gets accidental extra fights.
 *  - Challenger and opponent roles are recorded separately.
 *  - Arena layout and archetype rotate deterministically from the seed (reproducible schedule).
 *  - Ranking uses mean score minus a consistency penalty, so one lucky win does not beat steady play.
 *  - Finals: every finalist plays the same number of cross-mode matches (round-robin rotation),
 *    and the champion is the finalist with the best measured finals rating, not an average of genomes.
 */
public final class RiftTournament {
    public static final List<String> MODES = List.of("auto", "sword", "axe", "mace", "crystal", "cart");
    public static final int LAYOUTS = 4;

    /** Fixed opponent styles used for challenger trials. */
    public record Archetype(String name, String mode, Genome genome) {}

    /** Genome: shared base knobs (read by the combat goal) plus mode-specific knobs. */
    public record Genome(int id, float aggression, float strafeScale, float preferredRange, float jumpChance,
                         float predictionTicks, float comboTempo, float explosiveSafety, float defenseBias,
                         Map<String, Float> modeParams) {
        public float param(String key, float fallback) {
            Float v = modeParams == null ? null : modeParams.get(key);
            return v == null ? fallback : v;
        }
        public Genome blend(Genome o, int newId) {
            Map<String, Float> m = new TreeMap<>();
            if (modeParams != null) m.putAll(modeParams);
            if (o.modeParams != null) o.modeParams.forEach((k, v) -> m.merge(k, v, (x, y) -> (x + y) * 0.5F));
            return new Genome(newId, (aggression + o.aggression) / 2, (strafeScale + o.strafeScale) / 2,
                    (preferredRange + o.preferredRange) / 2, (jumpChance + o.jumpChance) / 2,
                    (predictionTicks + o.predictionTicks) / 2, (comboTempo + o.comboTempo) / 2,
                    (explosiveSafety + o.explosiveSafety) / 2, (defenseBias + o.defenseBias) / 2, m);
        }
    }

    /** name -> {min,max}; every mode has its own meaningful knobs. */
    static final Map<String, Map<String, float[]>> SPECS = new LinkedHashMap<>();
    private static void spec(String mode, Object... kv) {
        Map<String, float[]> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 3) m.put((String) kv[i], new float[]{(float) (double) (Double) kv[i + 1], (float) (double) (Double) kv[i + 2]});
        SPECS.put(mode, m);
    }
    static {
        spec("sword", "sprintResetTicks", 1.0, 6.0, "comboAggression", 0.6, 1.4, "critPreference", 0.0, 1.0, "strafeTicks", 6.0, 24.0);
        spec("axe", "shieldBaitTicks", 4.0, 30.0, "disableAggression", 0.5, 1.5, "punishDelay", 0.0, 8.0, "swapDelay", 1.0, 10.0);
        spec("mace", "launchTiming", 0.0, 10.0, "heightTarget", 4.0, 16.0, "smashTiming", 0.0, 6.0, "diveRisk", 0.0, 1.0, "recoveryBias", 0.0, 1.0);
        spec("crystal", "placeDelay", 0.0, 6.0, "safeDamageThreshold", 4.0, 14.0, "dtapTiming", 1.0, 6.0, "targetElevation", -1.0, 2.0, "totemPriority", 0.5, 1.5,
                "chargeTiming", 0.0, 8.0, "anchorSpacing", 1.0, 4.0, "detonationTiming", 0.0, 6.0, "selfDamageTolerance", 2.0, 10.0, "chainPlanning", 0.0, 1.0);
        spec("cart", "fireLaneDistance", 3.0, 12.0, "bowReleaseTicks", 14.0, 22.0, "crossbowAimLead", 0.0, 8.0, "cartPlaceDistance", 3.0, 10.0, "escapeTicks", 4.0, 30.0);
        spec("auto", "switchHysteresis", 10.0, 60.0, "riskTolerance", 0.0, 1.0, "bluffRate", 0.0, 0.5);
    }

    private static final class Stats {
        int fights, wins, losses, draws; double dealt, taken, ticks, resource;
        final List<Double> scores = new ArrayList<>();
        void add(double s, boolean won, boolean lost, double d, double t, double tk) {
            fights++; if (won) wins++; else if (lost) losses++; else draws++;
            dealt += d; taken += t; ticks += tk; scores.add(s);
        }
        double mean() { return fights == 0 ? 0 : scores.stream().mapToDouble(x -> x).average().orElse(0); }
        double sd() {
            if (scores.size() < 2) return 0; double m = mean();
            return Math.sqrt(scores.stream().mapToDouble(x -> (x - m) * (x - m)).sum() / (scores.size() - 1));
        }
        /** Consistency-adjusted rating: lucky single wins are penalised by variance. */
        double rating() { return fights == 0 ? Double.NEGATIVE_INFINITY : mean() - 0.5 * sd() + 20.0 * wins / fights; }
    }

    public record Entry(String mode, Genome genome) {}
    /** One scheduled match. opponentIsCandidate is true only in finals. */
    public record Match(boolean finals, String modeA, Genome a, String modeB, Genome b, String archetype, int layout, int seed) {}

    private final int candidates, trials, finalsPerFinalist, finalistsPerMode;
    private final long seed;
    private final Map<String, List<Genome>> genomes = new LinkedHashMap<>();
    private final Map<String, Stats> challenger = new HashMap<>();   // key mode:id
    private final Map<String, Stats> opponentRole = new HashMap<>(); // key archetype
    private final Map<String, Stats> finalsStats = new HashMap<>();
    private final List<Archetype> archetypes;
    private List<Match> finalsPlan;
    private int finalsCursor;
    private final List<String> history = new ArrayList<>();
    private Path store;

    public RiftTournament(int candidates, int trials, long seed) { this(candidates, trials, seed, 3, 4); }

    public RiftTournament(int candidates, int trials, long seed, int finalistsPerMode, int finalsPerFinalist) {
        if (candidates < 1 || trials < 1) throw new IllegalArgumentException("candidates/trials must be >= 1");
        this.candidates = candidates; this.trials = trials; this.seed = seed;
        this.finalistsPerMode = finalistsPerMode; this.finalsPerFinalist = finalsPerFinalist;
        for (String m : MODES) genomes.put(m, generate(m));
        archetypes = List.of(
                new Archetype("aggressive", "sword", baseline(1.25F, 0.9F, 2.6F, 0.3F, 3F, 1.3F, 3F, 0.8F)),
                new Archetype("defensive", "axe", baseline(0.85F, 0.8F, 3.2F, 0.1F, 3F, 0.9F, 4F, 1.4F)),
                new Archetype("explosive", "crystal", baseline(1.0F, 1.0F, 3.5F, 0.2F, 3F, 1.0F, 4.5F, 1.0F)),
                new Archetype("movement", "mace", baseline(1.0F, 1.3F, 4.0F, 0.4F, 4F, 1.0F, 4F, 1.0F)),
                new Archetype("adaptive", "auto", baseline(1.0F, 1.0F, 3.0F, 0.2F, 3F, 1.0F, 4F, 1.1F)));
    }

    private static Genome baseline(float a, float s, float r, float j, float p, float t, float e, float d) {
        return new Genome(-1, a, s, r, j, p, t, e, d, Map.of());
    }

    /** Stratified (Latin-hypercube) sampling: a seeded shuffle per dimension gives full coverage, no clones. */
    private List<Genome> generate(String mode) {
        Random rnd = new Random(seed * 31 + mode.hashCode());
        Map<String, float[]> spec = SPECS.getOrDefault(mode, Map.of());
        String[] baseKeys = {"aggression", "strafe", "range", "jump", "predict", "tempo", "safety", "defense"};
        List<String> dims = new ArrayList<>(Arrays.asList(baseKeys)); dims.addAll(spec.keySet());
        Map<String, int[]> perm = new HashMap<>();
        for (String d : dims) {
            int[] p = new int[candidates]; for (int i = 0; i < candidates; i++) p[i] = i;
            for (int i = candidates - 1; i > 0; i--) { int j = rnd.nextInt(i + 1); int t = p[i]; p[i] = p[j]; p[j] = t; }
            perm.put(d, p);
        }
        List<Genome> out = new ArrayList<>();
        for (int i = 0; i < candidates; i++) {
            final int idx = i;
            java.util.function.BiFunction<String, float[], Float> pick = (d, mm) -> {
                float u = (perm.get(d)[idx] + rnd.nextFloat()) / candidates;
                return mm[0] + u * (mm[1] - mm[0]);
            };
            Map<String, Float> mp = new TreeMap<>();
            for (var e : spec.entrySet()) mp.put(e.getKey(), pick.apply(e.getKey(), e.getValue()));
            float range = pick.apply("range", new float[]{2.4F, 5.2F});
            switch (mode) { case "sword" -> range *= 0.92F; case "axe" -> range *= 1.08F; case "mace" -> range *= 1.35F; default -> { } }
            out.add(new Genome(i, pick.apply("aggression", new float[]{0.78F, 1.3F}), pick.apply("strafe", new float[]{0.72F, 1.44F}),
                    range, pick.apply("jump", new float[]{0.08F, 0.42F}), pick.apply("predict", new float[]{1.5F, 6F}),
                    pick.apply("tempo", new float[]{0.72F, 1.38F}), pick.apply("safety", new float[]{2.5F, 6F}),
                    pick.apply("defense", new float[]{0.75F, 1.45F}), mp));
        }
        return out;
    }

    public int candidates() { return candidates; }
    public int trials() { return trials; }
    public Genome candidate(String mode, int id) { return genomes.get(norm(mode)).get(id); }
    public List<Archetype> archetypes() { return archetypes; }
    private static String norm(String m) { return MODES.contains(m) ? m : "auto"; }
    private static String key(String mode, int id) { return mode + ":" + id; }

    // ---- phase 1 -----------------------------------------------------------------
    public int trialsDone(String mode, int id) { Stats s = challenger.get(key(mode, id)); return s == null ? 0 : s.fights; }

    public boolean phase1Complete() {
        for (String m : MODES) for (int i = 0; i < candidates; i++) if (trialsDone(m, i) < trials) return false;
        return true;
    }

    /** Next challenger trial: lowest trial count first, so candidates are evenly served and none is skipped. */
    public Match nextPhase1() {
        for (int t = 0; t < trials; t++) for (String m : MODES) for (int i = 0; i < candidates; i++) {
            if (trialsDone(m, i) != t) continue;
            Archetype opp = archetypes.get(Math.floorMod(i + t * 2 + m.hashCode(), archetypes.size()));
            int layout = Math.floorMod(i + t, LAYOUTS);
            return new Match(false, m, genomes.get(m).get(i), opp.mode(), opp.genome(), opp.name(), layout,
                    (int) (seed * 7 + m.hashCode() * 13 + i * 101 + t));
        }
        return null;
    }

    /** Record a phase-1 result. Only the challenger counts toward candidate trials; the opponent only fills its role stats. */
    public void recordPhase1(Match m, Result challengerRes, Result opponentRes) {
        Stats s = challenger.computeIfAbsent(key(m.modeA(), m.a().id()), k -> new Stats());
        if (s.fights >= trials) return;            // hard cap: never exceed required trials
        s.add(score(challengerRes), challengerRes.won(), challengerRes.lost(), challengerRes.dealt(), challengerRes.taken(), challengerRes.ticks());
        s.resource += challengerRes.resourcesUsed();
        opponentRole.computeIfAbsent(m.archetype(), k -> new Stats())
                .add(score(opponentRes), opponentRes.won(), opponentRes.lost(), opponentRes.dealt(), opponentRes.taken(), opponentRes.ticks());
        history.add("P1 " + m.modeA() + "#" + m.a().id() + " vs " + m.archetype() + " L" + m.layout() + " -> "
                + (challengerRes.won() ? "W" : challengerRes.lost() ? "L" : "D"));
    }

    /** speedBonus comes from RiftLatencyScore: only successful, surviving, non-wasteful fast reactions earn it; failures subtract. */
    public record Result(double dealt, double taken, int ticks, boolean won, boolean lost, int resourcesUsed, double speedBonus) {
        public Result(double dealt, double taken, int ticks, boolean won, boolean lost, int resourcesUsed) { this(dealt, taken, ticks, won, lost, resourcesUsed, 0.0); }
        public static Result of(double dealt, double taken, int ticks, boolean won, boolean lost) { return new Result(dealt, taken, ticks, won, lost, 0); }
    }

    static double score(Result r) {
        return (r.won() ? 120.0 : 0.0) + Math.min(160.0, r.dealt()) * 1.25 - Math.min(160.0, r.taken()) * 1.65
                + Math.min(2400, r.ticks()) * 0.012 - r.resourcesUsed() * 0.5
                + Math.max(RiftLatencyScore.MIN_TOTAL, Math.min(RiftLatencyScore.MAX_TOTAL, r.speedBonus()));
    }

    public double rating(String mode, int id) { Stats s = challenger.get(key(mode, id)); return s == null ? Double.NEGATIVE_INFINITY : s.rating(); }

    /** Best measured candidate (only those that finished all trials); falls back to candidate 0 before any are measured. */
    public Genome best(String mode) {
        String m = norm(mode); Genome best = null; double br = Double.NEGATIVE_INFINITY;
        for (Genome g : genomes.get(m)) {
            Stats s = challenger.get(key(m, g.id()));
            if (s == null || s.fights < trials) continue;
            double r = s.rating(); if (r > br) { br = r; best = g; }
        }
        return best != null ? best : genomes.get(m).get(0);
    }

    public boolean modeComplete(String mode) {
        for (int i = 0; i < candidates; i++) if (trialsDone(norm(mode), i) < trials) return false;
        return true;
    }

    // ---- finals ------------------------------------------------------------------
    public List<Entry> finalists() {
        List<Entry> out = new ArrayList<>();
        for (String m : MODES) {
            if (!modeComplete(m)) continue;
            genomes.get(m).stream().sorted(Comparator.comparingDouble((Genome g) -> rating(m, g.id())).reversed())
                    .limit(finalistsPerMode).forEach(g -> out.add(new Entry(m, g)));
        }
        return out;
    }

    /** Matches each finalist plays in finals: finalsPerFinalist, bumped by one if needed so the total is even. */
    public int effectiveFinalsPerFinalist() {
        int n = finalists().size();
        return finalsPerFinalist + (((long) n * finalsPerFinalist) % 2 == 1 ? 1 : 0);
    }

    /**
     * Builds a fixed finals schedule where every finalist plays exactly the same number of matches.
     * Repeatedly pairs the two fighters with the most games still owed (Havel-Hakimi style), preferring
     * cross-mode pairings that have not happened yet. Same-mode or repeat pairings are a last resort.
     */
    public synchronized void planFinals() {
        List<Entry> f = finalists(); int n = f.size();
        finalsPlan = new ArrayList<>(); finalsCursor = 0;
        if (n < 2) return;
        int per = effectiveFinalsPerFinalist();
        int[] need = new int[n]; Arrays.fill(need, per);
        Map<String, Integer> played = new HashMap<>();
        int round = 0;
        while (true) {
            int ai = -1;
            for (int i = 0; i < n; i++) if (need[i] > 0 && (ai < 0 || need[i] > need[ai])) ai = i;
            if (ai < 0) break;
            int pick = -1; double bestScore = Double.NEGATIVE_INFINITY;
            for (int j = 0; j < n; j++) {
                if (j == ai || need[j] <= 0) continue;
                int times = played.getOrDefault(Math.min(ai, j) + "-" + Math.max(ai, j), 0);
                double sc = need[j] * 10.0 - times * 100.0 - (f.get(ai).mode().equals(f.get(j).mode()) ? 1000.0 : 0.0);
                if (sc > bestScore) { bestScore = sc; pick = j; }
            }
            if (pick < 0) break;   // cannot happen when per*n is even
            need[ai]--; need[pick]--;
            played.merge(Math.min(ai, pick) + "-" + Math.max(ai, pick), 1, Integer::sum);
            finalsPlan.add(new Match(true, f.get(ai).mode(), f.get(ai).genome(), f.get(pick).mode(), f.get(pick).genome(),
                    "finalist", Math.floorMod(round, LAYOUTS), (int) (seed * 11 + round * 977 + ai)));
            round++;
        }
    }

    /** Kept for API stability; planFinals already balances every finalist exactly. */
    public synchronized void fillFinalsGaps() { }

    public synchronized Match nextFinal() {
        if (!phase1Complete()) return null;
        if (finalsPlan == null) { planFinals(); fillFinalsGaps(); }
        return finalsCursor < finalsPlan.size() ? finalsPlan.get(finalsCursor) : null;
    }

    public synchronized void recordFinal(Match m, Result ra, Result rb) {
        if (finalsPlan == null || finalsCursor >= finalsPlan.size() || finalsPlan.get(finalsCursor) != m) return; // only the scheduled match counts
        finalsStats.computeIfAbsent(key(m.modeA(), m.a().id()), k -> new Stats()).add(score(ra), ra.won(), ra.lost(), ra.dealt(), ra.taken(), ra.ticks());
        finalsStats.computeIfAbsent(key(m.modeB(), m.b().id()), k -> new Stats()).add(score(rb), rb.won(), rb.lost(), rb.dealt(), rb.taken(), rb.ticks());
        history.add("FINAL " + key(m.modeA(), m.a().id()) + " vs " + key(m.modeB(), m.b().id()) + " -> "
                + (ra.won() ? "A" : rb.won() ? "B" : "draw"));
        finalsCursor++;
    }

    public synchronized boolean finalsComplete() { return finalsPlan != null && finalsCursor >= finalsPlan.size(); }

    /** Champion = finalist with the best rating measured in finals combat. Null until finals are finished. */
    public synchronized Entry champion() {
        if (!finalsComplete()) return null;
        Entry best = null; double br = Double.NEGATIVE_INFINITY;
        for (Entry e : finalists()) {
            Stats s = finalsStats.get(key(e.mode(), e.genome().id()));
            if (s == null) continue;
            double r = s.rating(); if (r > br) { br = r; best = e; }
        }
        return best;
    }

    public int finalsFights(String mode, int id) { Stats s = finalsStats.get(key(mode, id)); return s == null ? 0 : s.fights; }
    public int challengerWins(String mode, int id) { Stats s = challenger.get(key(mode, id)); return s == null ? 0 : s.wins; }
    public List<String> history() { return Collections.unmodifiableList(history); }

    public String report() {
        StringBuilder sb = new StringBuilder("RIFT tournament (" + candidates + " candidates x " + trials + " trials per mode, seed " + seed + "):");
        for (String m : MODES) {
            int done = 0; for (int i = 0; i < candidates; i++) if (trialsDone(m, i) >= trials) done++;
            Genome b = best(m);
            Stats bs = challenger.get(key(m, b.id()));
            sb.append("\n").append(m).append(": ").append(done).append("/").append(candidates).append(" complete");
            if (bs != null && bs.fights > 0) sb.append(", leader #").append(b.id() + 1).append(" ").append(bs.wins).append("W-").append(bs.losses)
                    .append("L-").append(bs.draws).append("D rating ").append(String.format("%.1f", bs.rating()));
        }
        Entry c = champion();
        if (c != null) sb.append("\nChampion (finals): ").append(c.mode()).append(" #").append(c.genome().id() + 1);
        return sb.toString();
    }

    // ---- persistence (genomes regenerate from the seed, only results are stored) -------------
    public void setStore(Path p) { store = p; }

    public synchronized void save() {
        if (store == null) return;
        Properties p = new Properties();
        p.setProperty("seed", Long.toString(seed)); p.setProperty("candidates", Integer.toString(candidates)); p.setProperty("trials", Integer.toString(trials));
        p.setProperty("finalsCursor", Integer.toString(finalsCursor));
        dump(p, "c.", challenger); dump(p, "f.", finalsStats); dump(p, "o.", opponentRole);
        try {
            Path tmp = store.resolveSibling(store.getFileName() + ".tmp");
            Files.createDirectories(store.toAbsolutePath().getParent());
            try (Writer w = Files.newBufferedWriter(tmp)) { p.store(w, "RIFT tournament v2"); }
            Files.move(tmp, store, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) { }
    }

    private static void dump(Properties p, String pre, Map<String, Stats> map) {
        map.forEach((k, s) -> {
            StringBuilder sb = new StringBuilder();
            sb.append(s.wins).append(',').append(s.losses).append(',').append(s.draws).append(',').append(s.dealt).append(',')
              .append(s.taken).append(',').append(s.ticks).append(',').append(s.resource);
            for (double d : s.scores) sb.append(';').append(d);
            p.setProperty(pre + k, sb.toString());
        });
    }

    /** Loads results only when seed/candidate/trial settings match; a changed configuration starts clean. */
    public synchronized void load() {
        if (store == null || !Files.isRegularFile(store)) return;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(store)) { p.load(r); } catch (IOException e) { return; }
        if (!Long.toString(seed).equals(p.getProperty("seed")) || !Integer.toString(candidates).equals(p.getProperty("candidates"))
                || !Integer.toString(trials).equals(p.getProperty("trials"))) return;
        load(p, "c.", challenger); load(p, "f.", finalsStats); load(p, "o.", opponentRole);
        for (Stats s : challenger.values()) if (s.fights > trials) { /* corrupt store: clamp */ while (s.scores.size() > trials) s.scores.remove(s.scores.size() - 1); s.fights = s.scores.size(); }
        try { int fc = Integer.parseInt(p.getProperty("finalsCursor", "0")); if (phase1Complete()) { planFinals(); fillFinalsGaps(); finalsCursor = Math.min(fc, finalsPlan.size()); } } catch (NumberFormatException ignored) { }
    }

    private static void load(Properties p, String pre, Map<String, Stats> map) {
        for (String k : p.stringPropertyNames()) {
            if (!k.startsWith(pre)) continue;
            try {
                String[] parts = p.getProperty(k).split(";");
                String[] h = parts[0].split(",");
                Stats s = new Stats(); s.wins = Integer.parseInt(h[0]); s.losses = Integer.parseInt(h[1]); s.draws = Integer.parseInt(h[2]);
                s.dealt = Double.parseDouble(h[3]); s.taken = Double.parseDouble(h[4]); s.ticks = Double.parseDouble(h[5]); s.resource = Double.parseDouble(h[6]);
                for (int i = 1; i < parts.length; i++) s.scores.add(Double.parseDouble(parts[i]));
                s.fights = s.scores.size();
                map.put(k.substring(pre.length()), s);
            } catch (RuntimeException ignored) { }
        }
    }
}

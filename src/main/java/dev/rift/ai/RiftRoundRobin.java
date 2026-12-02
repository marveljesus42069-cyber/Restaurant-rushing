package dev.rift.ai;

import java.util.*;

/**
 * Specialist-vs-specialist round robin (pure Java scheduler + statistics; the in-world runner must supply real fight
 * results). 5 specialists (sword, axe, mace, crystal, cart) give C(5,2) = 10 specialist pairs; each specialist also
 * fights AUTO (5 more matchups), so 15 matchups in total. Every matchup runs the SAME trial count, alternates
 * sides, and rotates arena layouts and seeds, with equal gear and health decided by the runner.
 *
 * Rankings: the specialist ranking uses ONLY the 10 specialist-vs-specialist matchups, so AUTO can never hide or
 * distort it. The vs-AUTO table is reported on its own.
 */
public final class RiftRoundRobin {
    public static final List<String> SPECIALISTS = RiftBrain.SPECIALISTS;
    public static final String AUTO = "auto";

    public record Matchup(String a, String b, boolean involvesAuto) {}
    public record Trial(Matchup matchup, int trialIndex, boolean aIsFirstSide, int layout, int seed) {}

    /** What the world reported for ONE fight, from `a`'s point of view. */
    public record Fight(boolean aWon, boolean bWon, int ticks, double dealtByA, double takenByA,
                        int totemPopsA, int totemPopsB, int combosA, int combosB,
                        int mechanicsTriedA, int mechanicsFailedA, int resourcesUsedA,
                        int mechanicsTriedB, int mechanicsFailedB, int resourcesUsedB) {}

    public static final class Stats {
        public int fights, wins, losses, draws, ticks, pops, popsInflicted, combos, tried, failed, resources;
        public double dealt, taken;
        public double winRate() { return fights == 0 ? 0 : (wins + 0.5 * draws) / fights; }
        public double avgTicks() { return fights == 0 ? 0 : (double) ticks / fights; }
        public double accuracy() { return tried == 0 ? 0 : 1.0 - (double) failed / tried; }
        public double resourcesPerFight() { return fights == 0 ? 0 : (double) resources / fights; }
    }

    private final int trialsPerMatchup;
    private final long seed;
    private final List<Matchup> matchups = new ArrayList<>();
    private final List<Trial> schedule = new ArrayList<>();
    private int cursor;
    private final Map<String, Stats> perMode = new LinkedHashMap<>();       // specialist-only stats
    private final Map<String, Stats> vsAuto = new LinkedHashMap<>();        // specialist vs AUTO
    private final Map<String, Stats> pair = new LinkedHashMap<>();          // "a|b" -> stats from a's side
    private final Map<String, Integer> done = new HashMap<>();

    public RiftRoundRobin(int trialsPerMatchup, long seed) {
        if (trialsPerMatchup < 2 || trialsPerMatchup % 2 != 0) throw new IllegalArgumentException("trials must be even and >= 2 so both sides are equal");
        this.trialsPerMatchup = trialsPerMatchup; this.seed = seed;
        for (int i = 0; i < SPECIALISTS.size(); i++)
            for (int j = i + 1; j < SPECIALISTS.size(); j++) matchups.add(new Matchup(SPECIALISTS.get(i), SPECIALISTS.get(j), false));
        for (String m : SPECIALISTS) matchups.add(new Matchup(m, AUTO, true));
        for (String m : SPECIALISTS) { perMode.put(m, new Stats()); vsAuto.put(m, new Stats()); }
        Random rnd = new Random(seed);
        // interleave matchups so a stopped run still has balanced coverage
        for (int t = 0; t < trialsPerMatchup; t++)
            for (Matchup m : matchups)
                schedule.add(new Trial(m, t, t % 2 == 0, t % RiftTournament.LAYOUTS, rnd.nextInt(Integer.MAX_VALUE)));
    }

    public List<Matchup> matchups() { return Collections.unmodifiableList(matchups); }
    public int totalTrials() { return schedule.size(); }
    public boolean complete() { return cursor >= schedule.size(); }
    public Trial next() { return complete() ? null : schedule.get(cursor); }

    private static String key(Matchup m) { return m.a() + "|" + m.b(); }

    public void record(Trial t, Fight f) {
        if (schedule.get(cursor) != t) throw new IllegalStateException("results must be recorded in schedule order");
        cursor++;
        done.merge(key(t.matchup()), 1, Integer::sum);
        add(pair.computeIfAbsent(key(t.matchup()), k -> new Stats()), f);
        Stats side = t.matchup().involvesAuto() ? vsAuto.get(t.matchup().a()) : perMode.get(t.matchup().a());
        add(side, f);
        if (!t.matchup().involvesAuto()) add(perMode.get(t.matchup().b()), mirror(f));   // b's own view of the same fight
    }

    private static Fight mirror(Fight f) {
        // dealt/taken swap: b dealt what a took and vice versa; every counter is swapped with its side
        return new Fight(f.bWon(), f.aWon(), f.ticks(), f.takenByA(), f.dealtByA(), f.totemPopsB(), f.totemPopsA(),
                f.combosB(), f.combosA(), f.mechanicsTriedB(), f.mechanicsFailedB(), f.resourcesUsedB(),
                f.mechanicsTriedA(), f.mechanicsFailedA(), f.resourcesUsedA());
    }

    private static void add(Stats s, Fight f) {
        s.fights++; s.ticks += f.ticks(); s.dealt += f.dealtByA(); s.taken += f.takenByA();
        if (f.aWon() && !f.bWon()) s.wins++; else if (f.bWon() && !f.aWon()) s.losses++; else s.draws++;
        s.pops += f.totemPopsA(); s.popsInflicted += f.totemPopsB(); s.combos += f.combosA();
        s.tried += f.mechanicsTriedA(); s.failed += f.mechanicsFailedA(); s.resources += f.resourcesUsedA();
    }

    public Stats specialistStats(String mode) { return perMode.get(mode); }
    public Stats vsAutoStats(String mode) { return vsAuto.get(mode); }
    public Stats pairStats(String a, String b) { return pair.get(a + "|" + b); }
    public int trialsDone(String a, String b) { return done.getOrDefault(a + "|" + b, 0); }

    /** Ranking over specialist-vs-specialist fights only. Ties break on damage balance. */
    public List<String> specialistRanking() { return rank(perMode); }
    /** Ranking of how each specialist did against AUTO (separate table). */
    public List<String> vsAutoRanking() { return rank(vsAuto); }

    private static List<String> rank(Map<String, Stats> m) {
        List<String> l = new ArrayList<>(m.keySet());
        l.sort((x, y) -> {
            int c = Double.compare(m.get(y).winRate(), m.get(x).winRate());
            if (c != 0) return c;
            return Double.compare(m.get(y).dealt - m.get(y).taken, m.get(x).dealt - m.get(x).taken);
        });
        return l;
    }

    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Round robin: %d matchups x %d trials (%d/%d done)%n", matchups.size(), trialsPerMatchup, cursor, schedule.size()));
        sb.append("SPECIALIST RANKING (specialist vs specialist only, AUTO excluded)\n");
        table(sb, rank(perMode), perMode);
        sb.append("SPECIALIST vs AUTO (separate table)\n");
        table(sb, rank(vsAuto), vsAuto);
        return sb.toString();
    }

    private static void table(StringBuilder sb, List<String> order, Map<String, Stats> m) {
        sb.append(String.format("%-8s %5s %4s %4s %4s %7s %7s %7s %5s %5s %6s %6s%n",
                "mode", "n", "W", "L", "D", "win%", "len(t)", "dmg+/-", "pops", "comb", "acc%", "res/f"));
        for (String k : order) {
            Stats s = m.get(k);
            sb.append(String.format("%-8s %5d %4d %4d %4d %6.1f%% %7.0f %+7.1f %5d %5d %5.1f%% %6.1f%n", k, s.fights, s.wins, s.losses, s.draws,
                    100 * s.winRate(), s.avgTicks(), (s.fights == 0 ? 0 : (s.dealt - s.taken) / s.fights), s.pops, s.combos,
                    100 * s.accuracy(), s.resourcesPerFight()));
        }
    }
}

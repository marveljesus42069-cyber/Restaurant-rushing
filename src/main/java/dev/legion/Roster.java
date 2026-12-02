package dev.legion;

import java.util.*;

/** Army composition: squads, classes, tiers, roles (pure). */
public final class Roster {
    private Roster() {}
    public static final int MIN = 20, MAX = 1000, DEFAULT = 128, SQUAD_SIZE = 8;
    public enum SoldierClass { INFANTRY, BREAKER, MARKSMAN, LANCER, CRUSHER, DEMOLITION }
    public enum Tier { RECRUIT, SOLDIER, VETERAN, ELITE, COMMANDER }
    public enum Role { FRONTLINE, FLANK, RANGED_SUPPORT, DEFENSE, RESERVE }

    public record Soldier(int id, int squad, boolean commander, SoldierClass cls, Tier tier) {}
    public record Squad(int id, Role role, List<Soldier> members) {}

    /** Behavioural parameters: lower reaction / higher accuracy is better. RIFT's reference is far better on every axis. */
    public record TierProfile(int reactionTicks, double prediction, double comboSkill, double aimErrorDeg, double mistakeRate) {}
    public static final TierProfile RIFT_REFERENCE = new TierProfile(1, 0.95, 0.95, 0.5, 0.02);

    public static TierProfile profile(Tier t) {
        return switch (t) {
            case RECRUIT -> new TierProfile(12, 0.20, 0.15, 9.0, 0.30);
            case SOLDIER -> new TierProfile(9, 0.35, 0.30, 6.0, 0.22);
            case VETERAN -> new TierProfile(6, 0.50, 0.50, 4.0, 0.15);
            case ELITE -> new TierProfile(4, 0.62, 0.65, 2.5, 0.10);
            case COMMANDER -> new TierProfile(3, 0.72, 0.75, 1.8, 0.07);
        };
    }

    public static boolean validSize(int n) { return n >= MIN && n <= MAX; }

    /** Deterministic roster from a seed. 128 soldiers -> 16 squads of 8, each led by a Commander. */
    public static List<Squad> plan(int n, long seed) {
        if (!validSize(n)) throw new IllegalArgumentException("army size must be " + MIN + ".." + MAX);
        Random rnd = new Random(seed);
        int squads = (n + SQUAD_SIZE - 1) / SQUAD_SIZE;
        SoldierClass[] quota = new SoldierClass[n]; int k = 0;
        double[] w = {0.35, 0.15, 0.15, 0.12, 0.13, 0.10};
        for (int c = 0; c < w.length; c++) { int cnt = (int) Math.round(w[c] * n); for (int i = 0; i < cnt && k < n; i++) quota[k++] = SoldierClass.values()[c]; }
        while (k < n) quota[k++] = SoldierClass.INFANTRY;
        List<SoldierClass> classes = new ArrayList<>(Arrays.asList(quota)); Collections.shuffle(classes, rnd);
        Tier[] mix = {Tier.RECRUIT, Tier.SOLDIER, Tier.VETERAN, Tier.ELITE};
        double[] tw = {0.30, 0.35, 0.22, 0.13};
        Role[] roles = Role.values();
        List<Squad> out = new ArrayList<>(); int id = 0;
        for (int s = 0; s < squads; s++) {
            List<Soldier> m = new ArrayList<>();
            int size = Math.min(SQUAD_SIZE, n - s * SQUAD_SIZE);
            for (int i = 0; i < size; i++) {
                boolean cmd = i == 0; double r = rnd.nextDouble(); Tier t = Tier.RECRUIT; double acc = 0;
                for (int j = 0; j < mix.length; j++) { acc += tw[j]; if (r < acc) { t = mix[j]; break; } }
                m.add(new Soldier(id++, s, cmd, classes.get(id - 1), cmd ? Tier.COMMANDER : t));
            }
            out.add(new Squad(s, roles[s % roles.length], m));
        }
        return out;
    }

    /** Staggered thinking: only ~1/interval of the army runs a full decision on any tick. */
    public static boolean thinksThisTick(int soldierId, long tick, int interval) { return Math.floorMod(soldierId + tick, interval) == 0; }
}

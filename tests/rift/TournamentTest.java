import dev.rift.ai.RiftTournament;
import dev.rift.ai.RiftTournament.*;
import java.util.*;

public class TournamentTest {
    static int fails = 0;
    static void check(boolean ok, String name) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) fails++; }

    static Result res(Random r, boolean win, boolean loss) {
        return new Result(r.nextInt(20), r.nextInt(20), 400 + r.nextInt(1500), win, loss, 0);
    }

    static RiftTournament runAll(long seed, int cands, int trials) {
        RiftTournament t = new RiftTournament(cands, trials, seed);
        Random sim = new Random(seed);
        Match m; int guard = 0;
        while ((m = t.nextPhase1()) != null && guard++ < 100000) {
            boolean w = sim.nextInt(3) == 0, l = !w && sim.nextBoolean();
            t.recordPhase1(m, res(sim, w, l), res(sim, l, w));
        }
        while ((m = t.nextFinal()) != null && guard++ < 200000) {
            boolean w = sim.nextBoolean();
            t.recordFinal(m, res(sim, w, !w), res(sim, !w, w));
        }
        return t;
    }

    public static void main(String[] a) {
        RiftTournament t = runAll(42, 12, 3);
        boolean equal = true;
        for (String mode : RiftTournament.MODES) for (int i = 0; i < 12; i++) if (t.trialsDone(mode, i) != 3) equal = false;
        check(equal, "every candidate has exactly the required trials");
        check(t.phase1Complete(), "phase 1 completes");

        // Sparring/opponent bookkeeping must not add trials: re-recording a full candidate is capped
        Match fake = new Match(false, "sword", t.candidate("sword", 0), "axe", t.archetypes().get(1).genome(), "defensive", 0, 1);
        t.recordPhase1(fake, Result.of(5, 5, 100, true, false), Result.of(5, 5, 100, false, true));
        check(t.trialsDone("sword", 0) == 3, "extra result cannot exceed trial cap");

        // Opponents are fixed archetypes (id -1), never tournament candidates
        boolean noCandOpp = true;
        RiftTournament t2 = new RiftTournament(6, 2, 7); Match m;
        while ((m = t2.nextPhase1()) != null) {
            if (m.b().id() != -1) noCandOpp = false;
            t2.recordPhase1(m, Result.of(1, 1, 100, false, false), Result.of(1, 1, 100, false, false));
        }
        check(noCandOpp, "phase-1 opponents are baseline archetypes, not candidates");

        // Finals: each finalist plays the same number of matches
        Set<Integer> counts = new HashSet<>();
        for (Entry e : t.finalists()) counts.add(t.finalsFights(e.mode(), e.genome().id()));
        check(counts.size() == 1 && counts.iterator().next() == t.effectiveFinalsPerFinalist(), "all finalists played identical finals schedule: " + counts);
        check(t.finalsComplete() && t.champion() != null, "champion chosen only after finals, from finals ratings");

        // Reproducibility
        RiftTournament r1 = runAll(99, 8, 3), r2 = runAll(99, 8, 3), r3 = runAll(100, 8, 3);
        check(r1.report().equals(r2.report()), "same seed reproduces identical results");
        check(r1.history().equals(r2.history()), "same seed reproduces identical schedule");
        check(!r1.history().equals(r3.history()), "different seed changes the schedule");

        // Mode-specific parameters
        check(t.candidate("mace", 0).modeParams().containsKey("heightTarget"), "mace genome has mace parameters");
        check(t.candidate("cart", 0).modeParams().containsKey("bowReleaseTicks"), "cart genome has cart parameters");
        check(t.candidate("crystal", 0).modeParams().containsKey("chainPlanning"), "crystal genome carries anchor parameters");
        check(!t.candidate("sword", 0).modeParams().containsKey("heightTarget"), "sword genome has no mace parameters");

        // Stratified coverage: no two candidates share the same sampled aggression
        Set<Float> ag = new HashSet<>();
        for (int i = 0; i < 12; i++) ag.add(t.candidate("sword", i).aggression());
        check(ag.size() == 12, "candidates are not clones");

        // Consistency: a steady performer should outrank a lucky one-win performer
        RiftTournament t3 = new RiftTournament(2, 3, 5);
        Match m0 = new Match(false, "sword", t3.candidate("sword", 0), "sword", t3.archetypes().get(0).genome(), "aggressive", 0, 0);
        Match m1 = new Match(false, "sword", t3.candidate("sword", 1), "sword", t3.archetypes().get(0).genome(), "aggressive", 0, 0);
        for (int k = 0; k < 3; k++) t3.recordPhase1(m0, Result.of(30, 6, 1200, true, false), Result.of(6, 30, 1200, false, true));
        t3.recordPhase1(m1, Result.of(80, 0, 2000, true, false), Result.of(0, 80, 2000, false, true));
        t3.recordPhase1(m1, Result.of(0, 60, 200, false, true), Result.of(60, 0, 200, true, false));
        t3.recordPhase1(m1, Result.of(0, 60, 200, false, true), Result.of(60, 0, 200, true, false));
        check(t3.rating("sword", 0) > t3.rating("sword", 1), "consistent candidate outranks erratic one");

        // Persistence round trip
        try {
            java.nio.file.Path p = java.nio.file.Files.createTempFile("rift", ".props");
            t.setStore(p); t.save();
            RiftTournament t4 = new RiftTournament(12, 3, 42); t4.setStore(p); t4.load();
            check(t4.phase1Complete() && t4.finalsComplete(), "saved results reload with same seed");
            RiftTournament t5 = new RiftTournament(12, 3, 43); t5.setStore(p); t5.load();
            check(!t5.phase1Complete(), "different seed does not load stale results");
        } catch (Exception e) { check(false, "persistence: " + e); }

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}

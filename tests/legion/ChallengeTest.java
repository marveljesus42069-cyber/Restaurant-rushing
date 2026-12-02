import dev.legion.*;
import java.util.List;

public class ChallengeTest {
    static int fails = 0;
    static void check(boolean ok, String n) { if (!ok) { fails++; System.out.println("FAIL: " + n); } else System.out.println("PASS " + n); }

    static class Fake implements ChallengeRunner.Arena {
        int soldiers, squads, pops; boolean rift = true; double hp = 20, mspt = 10; boolean cleaned, spawned; int killPerTick, riftDiesAt = -1, t;
        public void spawn(List<Roster.Squad> s) { spawned = true; soldiers = s.stream().mapToInt(q -> q.members().size()).sum(); squads = s.size(); }
        public int soldiersAlive() { return soldiers; } public int squadsAlive() { return squads; }
        public boolean riftAlive() { return rift; } public double riftHealth() { return hp; } public int riftTotemPops() { return pops; }
        public double damageDealtByRift() { return 100; } public double damageTakenByRift() { return 40; }
        public double avgMspt() { return mspt; } public void cleanup() { cleaned = true; }
        void step() { t++; soldiers = Math.max(0, soldiers - killPerTick); squads = (soldiers + 7) / 8; if (riftDiesAt > 0 && t >= riftDiesAt) rift = false; }
    }

    public static void main(String[] a) {
        Fake f = new Fake(); f.killPerTick = 8;
        ChallengeRunner r = new ChallengeRunner(f, 128, 7L, 6000, 0.05);
        check(r.start() && f.spawned && r.soldiersStarted() == 128, "128 soldiers deployed when load is measured and fine");
        int guard = 0; while (!r.tick() && guard++ < 1000) f.step();
        check(r.state() == ChallengeRunner.State.FINISHED && r.report().classify() == BattleReport.Outcome.RIFT_VICTORY, "legion wiped = RIFT victory");
        check(r.report().soldiersDefeated == 128 && f.cleaned, "report counts defeated soldiers and cleans up");

        Fake g = new Fake(); g.riftDiesAt = 50;
        ChallengeRunner r2 = new ChallengeRunner(g, 128, 7L, 6000, 0.05); r2.start();
        guard = 0; while (!r2.tick() && guard++ < 1000) g.step();
        check(r2.report().classify() == BattleReport.Outcome.LEGION_VICTORY && r2.report().riftHealthEnd == 0.0, "RIFT dead = legion victory");

        Fake h = new Fake();
        ChallengeRunner r3 = new ChallengeRunner(h, 128, 7L, 100, 0.05); r3.start();
        guard = 0; while (!r3.tick() && guard++ < 1000) h.step();
        check(r3.report().classify() == BattleReport.Outcome.TIME_LIMIT && r3.report().ticksSurvived == 100, "nobody wins by the limit = time limit");

        Fake busy = new Fake(); busy.mspt = 44.5;
        ChallengeRunner r4 = new ChallengeRunner(busy, 500, 7L, 6000, 0.5);
        check(!r4.start() && r4.state() == ChallengeRunner.State.REFUSED && !busy.spawned, "overloaded server refuses instead of spawning");
        Fake un = new Fake(); un.mspt = -1;
        ChallengeRunner r5 = new ChallengeRunner(un, 1000, 7L, 6000, -1);
        check(r5.start() && r5.soldiersStarted() == Deployment.UNMEASURED_CAP, "unmeasured server is capped at " + Deployment.UNMEASURED_CAP);
        check(!new ChallengeRunner(new Fake(), 10, 1L, 100, 0.05).start(), "below the 20 minimum is refused");
        if (fails > 0) { System.out.println(fails + " FAILED"); System.exit(1); } else System.out.println("ALL PASSED");
    }
}

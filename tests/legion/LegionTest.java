import dev.legion.*;
import dev.legion.Roster.*;
import java.util.*;

public class LegionTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }
    public static void main(String[] a) {
        List<Squad> r = Roster.plan(128, 1);
        check(r.size() == 16 && r.stream().allMatch(s -> s.members().size() == 8), "128 soldiers -> 16 squads of 8");
        check(r.stream().allMatch(s -> s.members().get(0).commander() && s.members().get(0).tier() == Tier.COMMANDER), "each squad has one Commander");
        check(r.stream().mapToLong(s -> s.members().stream().filter(Soldier::commander).count()).sum() == 16, "exactly 16 commanders");
        Set<Integer> ids = new HashSet<>(); r.forEach(s -> s.members().forEach(m -> ids.add(m.id())));
        check(ids.size() == 128, "unique soldier ids");
        Map<SoldierClass, Long> cls = new EnumMap<>(SoldierClass.class);
        r.forEach(s -> s.members().forEach(m -> cls.merge(m.cls(), 1L, Long::sum)));
        check(cls.size() == 6 && cls.get(SoldierClass.DEMOLITION) < cls.get(SoldierClass.INFANTRY), "all six classes present; demolition rarer than infantry");
        check(Roster.plan(128, 1).equals(Roster.plan(128, 1)) && !Roster.plan(128, 1).equals(Roster.plan(128, 2)), "roster reproducible from seed");
        check(Roster.plan(20, 0).size() == 3 && Roster.plan(1000, 0).size() == 125, "size bounds 20 and 1000 supported");
        boolean thrown = false; try { Roster.plan(19, 0); } catch (IllegalArgumentException e) { thrown = true; }
        boolean thrown2 = false; try { Roster.plan(1001, 0); } catch (IllegalArgumentException e) { thrown2 = true; }
        check(thrown && thrown2, "sizes outside 20..1000 rejected");
        TierProfile rift = Roster.RIFT_REFERENCE;
        boolean weaker = true;
        for (Tier t : Tier.values()) { TierProfile p = Roster.profile(t);
            weaker &= p.reactionTicks() > rift.reactionTicks() && p.prediction() < rift.prediction() && p.comboSkill() < rift.comboSkill() && p.aimErrorDeg() > rift.aimErrorDeg() && p.mistakeRate() > rift.mistakeRate(); }
        check(weaker, "every tier is weaker than RIFT on every behavioural axis");
        check(Roster.profile(Tier.RECRUIT).reactionTicks() > Roster.profile(Tier.COMMANDER).reactionTicks() && Roster.profile(Tier.RECRUIT).prediction() < Roster.profile(Tier.COMMANDER).prediction(), "tiers differ in behaviour, not just health");
        for (Formation.Type t : Formation.Type.values()) {
            double[][] p = Formation.positions(t, 128, 8, 5);
            check(p.length == 128 && Formation.minPairDistance(p) >= 0.99, t + " formation: 128 distinct, non-overlapping positions (min gap " + String.format("%.2f", Formation.minPairDistance(p)) + ")");
        }
        check(Formation.positions(Formation.Type.CIRCLE, 1000, 8, 1).length == 1000 && Formation.minPairDistance(Formation.positions(Formation.Type.CIRCLE, 1000, 8, 1)) >= 1.0, "1000 soldiers fit in rings without overlap");
        check(Arrays.deepEquals(Formation.positions(Formation.Type.RANDOM, 50, 10, 3), Formation.positions(Formation.Type.RANDOM, 50, 10, 3)), "random deployment reproducible");
        check(Deployment.decide(1000, -1, -1, 0).allowed() == 128, "unmeasured server: 1000 request capped, never claimed smooth");
        check(Deployment.decide(1000, 20, 0.01, 0).allowed() == 1000, "measured headroom allows full army");
        check(Deployment.decide(1000, 44, 0.05, 0).allowed() < 100 && Deployment.decide(1000, 44, 0.05, 0).reduced(), "loaded server reduces deployment and says so");
        check(Deployment.decide(1000, 50, 0.05, 0).allowed() == 0, "overloaded server refuses");
        check(Deployment.decide(5, 10, 0.01, 0).allowed() == 0, "invalid size refused");
        int thinkers = 0; for (int id = 0; id < 1000; id++) if (Roster.thinksThisTick(id, 7, 5)) thinkers++;
        check(thinkers == 200, "staggered AI: 1/5 of 1000 soldiers think per tick");
        BattleReport b = new BattleReport(); b.soldiersStart = 8; b.soldiersDefeated = 8;
        check(b.classify() == BattleReport.Outcome.RIFT_VICTORY, "all soldiers dead -> RIFT victory");
        b.soldiersDefeated = 3; b.riftDead = true; check(b.classify() == BattleReport.Outcome.LEGION_VICTORY, "RIFT dead -> Legion victory");
        b.soldiersDefeated = 8; check(b.classify() == BattleReport.Outcome.DRAW, "both wiped -> draw");
        b.riftDead = false; b.soldiersDefeated = 3; check(b.classify() == BattleReport.Outcome.TIME_LIMIT, "neither wiped -> time limit");
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}

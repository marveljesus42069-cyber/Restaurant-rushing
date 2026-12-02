package dev.legion;

import java.util.List;

/**
 * Tick-driven RIFT vs Legion challenge (pure Java). The game side implements Arena; this class owns the rules:
 * deployment is gated by measured load, the roster comes from the seed, the fight ends on RIFT death, legion wipe or the time limit,
 * and the result is a BattleReport built only from what the arena reports. No RIFT classes are imported.
 */
public final class ChallengeRunner {
    public interface Arena {
        void spawn(List<Roster.Squad> squads);        // put the soldiers and RIFT in the arena
        int soldiersAlive();
        int squadsAlive();
        boolean riftAlive();
        double riftHealth();
        int riftTotemPops();
        double damageDealtByRift();
        double damageTakenByRift();
        double avgMspt();                              // measured server ms per tick, negative = unmeasured
        void cleanup();
    }

    public enum State { NEW, REFUSED, RUNNING, FINISHED }
    private final Arena arena; private final int requested; private final long seed; private final int timeLimit;
    private final double msptPerSoldier;
    private State state = State.NEW; private int ticks, started, squadsStart; private String message = "";
    private BattleReport report;

    public ChallengeRunner(Arena arena, int requested, long seed, int timeLimitTicks, double msptPerSoldierMeasured) {
        this.arena = arena; this.requested = requested; this.seed = seed;
        this.timeLimit = Math.max(20, timeLimitTicks); this.msptPerSoldier = msptPerSoldierMeasured;
    }

    public State state() { return state; }
    public String message() { return message; }
    public BattleReport report() { return report; }
    public int soldiersStarted() { return started; }

    public boolean start() {
        Deployment.Decision d = Deployment.decide(requested, arena.avgMspt(), msptPerSoldier, 0);
        message = d.message();
        if (d.allowed() < Roster.MIN) { state = State.REFUSED; return false; }   // never run a "legion" smaller than the minimum
        List<Roster.Squad> squads = Roster.plan(d.allowed(), seed);
        started = d.allowed(); squadsStart = squads.size();
        arena.spawn(squads);
        state = State.RUNNING;
        return true;
    }

    /** @return true once the challenge has finished and report() is ready */
    public boolean tick() {
        if (state != State.RUNNING) return state == State.FINISHED;
        ticks++;
        boolean riftDead = !arena.riftAlive();
        boolean legionDead = arena.soldiersAlive() <= 0;
        if (riftDead || legionDead || ticks >= timeLimit) finish(riftDead);
        return state == State.FINISHED;
    }

    private void finish(boolean riftDead) {
        BattleReport r = new BattleReport();
        r.seed = seed; r.soldiersStart = started; r.soldiersDefeated = started - arena.soldiersAlive();
        r.squadsStart = squadsStart; r.squadsDefeated = squadsStart - arena.squadsAlive();
        r.riftDead = riftDead; r.riftHealthEnd = riftDead ? 0.0 : arena.riftHealth(); r.riftTotemPops = arena.riftTotemPops();
        r.ticksSurvived = ticks; r.timeLimitTicks = timeLimit;
        r.damageDealt = arena.damageDealtByRift(); r.damageTaken = arena.damageTakenByRift();
        report = r; state = State.FINISHED; arena.cleanup();
    }

    /** Abort (e.g. /legion stop): cleans up and reports what happened so far as a time-limit result. */
    public void abort() { if (state == State.RUNNING) finish(!arena.riftAlive()); }
}

package dev.legion;

/** Challenge result (pure). Numbers come from the game side; classification is deterministic. */
public final class BattleReport {
    public enum Outcome { LEGION_VICTORY, RIFT_VICTORY, DRAW, TIME_LIMIT }
    public int soldiersStart, soldiersDefeated, squadsDefeated, squadsStart, riftTotemPops, ticksSurvived, timeLimitTicks;
    public double damageDealt, damageTaken, riftHealthEnd; public boolean riftDead; public long seed;

    public int soldiersRemaining() { return soldiersStart - soldiersDefeated; }

    public Outcome classify() {
        boolean legionDead = soldiersRemaining() <= 0;
        if (riftDead && legionDead) return Outcome.DRAW;
        if (riftDead) return Outcome.LEGION_VICTORY;
        if (legionDead) return Outcome.RIFT_VICTORY;
        return Outcome.TIME_LIMIT;
    }

    public String text() {
        return String.format("Legion battle report (seed %d): %s%nSoldiers defeated %d/%d, squads defeated %d/%d, remaining %d%nRIFT survived %d ticks (limit %d), health %.1f, totem pops %d%nDamage dealt %.1f, taken %.1f",
                seed, classify(), soldiersDefeated, soldiersStart, squadsDefeated, squadsStart, soldiersRemaining(), ticksSurvived, timeLimitTicks, riftHealthEnd, riftTotemPops, damageDealt, damageTaken);
    }
}

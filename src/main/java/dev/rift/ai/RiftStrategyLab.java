package dev.rift.ai;

import dev.rift.ai.RiftTournament.Genome;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;

import java.nio.file.Path;
import java.util.List;

/**
 * Minecraft-facing facade over {@link RiftTournament}. All scheduling, scoring and persistence
 * logic lives in the pure-Java tournament so it can be unit tested.
 *
 * Configuration (JVM properties): -Drift.candidates=40 -Drift.trials=3 -Drift.seed=1337
 *
 * Live fights against real players are NOT recorded into candidate trials; only scheduled lab
 * matches count, so every candidate gets exactly its required trials.
 */
public final class RiftStrategyLab {
    private static RiftTournament tournament = create();
    private static Path storePath;

    private RiftStrategyLab() {}

    private static RiftTournament create() {
        int c = Integer.getInteger("rift.candidates", 40), t = Integer.getInteger("rift.trials", 3);
        long s = Long.getLong("rift.seed", 1337L);
        return new RiftTournament(Math.max(1, c), Math.max(1, t), s);
    }

    public static synchronized void load(Path path) {
        storePath = path;
        tournament = create();
        tournament.setStore(path);
        tournament.load();
    }

    public static synchronized void save() { tournament.save(); }

    public static List<String> modes() { return RiftTournament.MODES; }

    public static synchronized Genome best(String mode) { return tournament.best(mode); }

    /** Live play uses the best measured candidate; it never consumes a tournament trial. */
    public static synchronized Genome beginEncounter(String mode) { return tournament.best(mode); }

    /** Intentionally a no-op: live encounters are unscheduled and must not give a candidate extra trials. */
    public static void record(String mode, int candidateId, double dealt, double taken, int ticks, boolean won) { }

    /** The finals champion's genome, or null until finals have actually been fought. */
    public static synchronized Genome champion() {
        RiftTournament.Entry e = tournament.champion();
        return e == null ? null : e.genome();
    }

    public static synchronized RiftTournament.Match nextMatch() {
        if (!tournament.phase1Complete()) return tournament.nextPhase1();
        return tournament.nextFinal();
    }

    public static synchronized void recordMatch(RiftTournament.Match m, RiftTournament.Result a, RiftTournament.Result b) {
        if (m.finals()) tournament.recordFinal(m, a, b); else tournament.recordPhase1(m, a, b);
        tournament.save();
    }

    public static synchronized String report() { return tournament.report(); }

    /**
     * Live-play AUTO brain: the finals champion (when one exists) blended with the specialist that best
     * suits the matchup. NOT used in lab matches - there the candidate under test is used as-is.
     */
    public static synchronized Genome fusedFor(LivingEntity enemy, double distanceSquared, Genome autoCandidate) {
        String specialist = "sword";
        if (enemy.isBlocking()) specialist = "axe";
        else if (!enemy.onGround() || enemy.getArmorValue() >= 12) specialist = "mace";
        else if (distanceSquared > 64.0 && distanceSquared < 625.0) specialist = "cart";
        else if (enemy.getMainHandItem().is(Items.MACE)) specialist = "crystal";
        Genome champ = champion();
        Genome base = champ != null ? champ : (autoCandidate == null ? best("auto") : autoCandidate);
        return base.blend(best(specialist), -1);
    }
}

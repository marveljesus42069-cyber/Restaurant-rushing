package dev.legion.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.legion.ChallengeRunner;
import dev.legion.Formation;
import dev.legion.Roster;
import dev.legion.entity.LegionSoldier;
import dev.legion.mod.LegionMod;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** /legion challenge <size> | stop | status. Spawns RIFT (found by registry id, no RIFT import) and the army, then runs ChallengeRunner. */
public final class LegionCommand {
    private LegionCommand() {}
    private static ChallengeRunner runner;
    private static Arena arena;
    private static final long SEED = 1337L;
    private static final int TIME_LIMIT = 20 * 60 * 5;         // 5 minutes

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("legion").requires(s -> s.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.literal("challenge")
                                .executes(c -> challenge(c, Roster.DEFAULT))
                                .then(Commands.argument("size", IntegerArgumentType.integer(Roster.MIN, Roster.MAX))
                                        .executes(c -> challenge(c, IntegerArgumentType.getInteger(c, "size")))))
                        .then(Commands.literal("stop").executes(LegionCommand::stop))
                        .then(Commands.literal("status").executes(LegionCommand::status))));
    }

    private static int challenge(CommandContext<CommandSourceStack> c, int size) {
        if (runner != null && runner.state() == ChallengeRunner.State.RUNNING) { c.getSource().sendFailure(Component.literal("A challenge is already running. /legion stop first.")); return 0; }
        ServerLevel level = c.getSource().getLevel();
        arena = new Arena(level, BlockPos.containing(c.getSource().getPosition()), c.getSource().getServer());
        // msptPerSoldier is unmeasured on a first run (-1), so Deployment caps the army at 128 until you have measured data.
        runner = new ChallengeRunner(arena, size, SEED, TIME_LIMIT, -1);
        boolean ok = runner.start();
        c.getSource().sendSuccess(() -> Component.literal(runner.message()), true);
        return ok ? 1 : 0;
    }

    private static int stop(CommandContext<CommandSourceStack> c) {
        if (runner == null || runner.state() != ChallengeRunner.State.RUNNING) { c.getSource().sendFailure(Component.literal("No challenge is running.")); return 0; }
        runner.abort(); announce(c.getSource().getServer()); return 1;
    }

    private static int status(CommandContext<CommandSourceStack> c) {
        String text = runner == null ? "No challenge yet." : arena == null ? runner.state().toString()
                : runner.state() + ": soldiers alive " + arena.soldiersAlive() + "/" + runner.soldiersStarted() + ", RIFT health " + String.format("%.1f", arena.riftHealth());
        c.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    public static void tick(MinecraftServer server) {
        if (runner == null || runner.state() != ChallengeRunner.State.RUNNING) return;
        arena.tickAssist();
        if (runner.tick()) announce(server);
    }

    private static void announce(MinecraftServer server) {
        if (runner.report() == null) return;
        for (String line : runner.report().text().split("\n")) server.getPlayerList().broadcastSystemMessage(Component.literal(line), false);
    }

    /** The in-world side of ChallengeRunner. Every number is read from live entities, nothing is estimated. */
    static final class Arena implements ChallengeRunner.Arena {
        private final ServerLevel level; private final BlockPos center; private final MinecraftServer server;
        private final List<UUID> soldiers = new ArrayList<>();
        private UUID riftId; private int squadsStart, startReserve = -1;
        private double lastRiftHealth = -1, taken, dealt; private final java.util.Map<UUID, Float> lastHealth = new java.util.HashMap<>();
        private long tick;

        Arena(ServerLevel level, BlockPos center, MinecraftServer server) { this.level = level; this.center = center; this.server = server; }

        @Override public void spawn(List<Roster.Squad> squads) {
            squadsStart = squads.size();
            var riftType = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.fromNamespaceAndPath("rift", "rift")).orElse(null);
            if (riftType != null) {
                var rift = riftType.create(level, EntitySpawnReason.COMMAND);
                if (rift != null) { rift.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5); level.addFreshEntity(rift); riftId = rift.getUUID(); startReserve = reserveOf(rift); }
            }
            int n = squads.stream().mapToInt(s -> s.members().size()).sum();
            double[][] pos = Formation.positions(Formation.Type.SURROUND, n, 14.0, SEED);
            int i = 0;
            for (Roster.Squad squad : squads) for (Roster.Soldier s : squad.members()) {
                LegionSoldier e = LegionMod.SOLDIER.create(level, EntitySpawnReason.COMMAND);
                if (e == null) continue;
                int x = center.getX() + (int) Math.round(pos[i][0]), z = center.getZ() + (int) Math.round(pos[i][1]); i++;
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);   // surface only; caves/overhangs not checked
                e.setPos(x + 0.5, y, z + 0.5); e.assign(s);
                if (level.addFreshEntity(e)) { soldiers.add(e.getUUID()); lastHealth.put(e.getUUID(), e.getHealth()); }
            }
        }

        private LivingEntity rift() { return riftId == null ? null : level.getEntity(riftId) instanceof LivingEntity l ? l : null; }
        private static int reserveOf(Object rift) {      // RIFT's totem reserve by reflection, so no RIFT import; -1 if unavailable
            try { return (int) rift.getClass().getMethod("getTotemReserve").invoke(rift); } catch (ReflectiveOperationException | RuntimeException e) { return -1; }
        }

        /** Keep RIFT pointed at the nearest living soldier and sample damage. Soldiers target RIFT by their own goal. */
        void tickAssist() {
            tick++;
            LivingEntity rift = rift();
            if (rift != null) {
                if (lastRiftHealth >= 0 && rift.getHealth() < lastRiftHealth) taken += lastRiftHealth - rift.getHealth();
                lastRiftHealth = rift.getHealth();
                if (tick % 10 == 0 && rift instanceof Mob m && (m.getTarget() == null || !m.getTarget().isAlive())) {
                    LegionSoldier best = null; double bd = Double.MAX_VALUE;
                    for (UUID id : soldiers) if (level.getEntity(id) instanceof LegionSoldier s && s.isAlive()) { double d = s.distanceToSqr(rift); if (d < bd) { bd = d; best = s; } }
                    if (best != null) m.setTarget(best);
                }
            }
            for (UUID id : soldiers) if (level.getEntity(id) instanceof LegionSoldier s) {
                float prev = lastHealth.getOrDefault(id, s.getHealth());
                if (s.getHealth() < prev) dealt += prev - s.getHealth();
                lastHealth.put(id, s.getHealth());
            }
        }

        @Override public int soldiersAlive() { int n = 0; for (UUID id : soldiers) if (level.getEntity(id) instanceof LegionSoldier s && s.isAlive()) n++; return n; }
        @Override public int squadsAlive() {
            java.util.Set<Integer> alive = new java.util.HashSet<>();
            for (UUID id : soldiers) if (level.getEntity(id) instanceof LegionSoldier s && s.isAlive()) alive.add(s.squadId());
            return alive.size();
        }
        @Override public boolean riftAlive() { LivingEntity r = rift(); return r != null && r.isAlive(); }
        @Override public double riftHealth() { LivingEntity r = rift(); return r == null ? 0.0 : r.getHealth(); }
        @Override public int riftTotemPops() { LivingEntity r = rift(); int now = r == null ? -1 : reserveOf(r); return startReserve < 0 || now < 0 ? 0 : Math.max(0, startReserve - now); }
        @Override public double damageDealtByRift() { return dealt; }
        @Override public double damageTakenByRift() { return taken; }
        @Override public double avgMspt() { return server.getAverageTickTimeNanos() / 1_000_000.0; }   // unverified on 26.2, same call RIFT's /rift latency uses
        @Override public void cleanup() {
            for (UUID id : soldiers) { var e = level.getEntity(id); if (e != null) e.discard(); }
            LivingEntity r = rift(); if (r != null) r.discard();
            soldiers.clear();
        }
    }
}

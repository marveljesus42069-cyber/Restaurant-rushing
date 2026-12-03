package dev.rift.lab;

import dev.rift.RiftMod;
import dev.rift.ai.RiftStrategyLab;
import dev.rift.ai.RiftTournament;
import dev.rift.entity.RiftCombatBot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * /rift lab auto: runs real bot-vs-bot fights, one at a time, with no human input.
 * Phase 1: every candidate of every mode gets exactly its required trials against fixed baseline
 * archetypes (aggressive, defensive, explosive, movement, adaptive) on rotating terrain layouts.
 * Phase 2: finalists play a balanced cross-mode schedule; the champion is chosen from finals results.
 * The schedule, scoring and persistence live in RiftTournament (unit tested).
 * WARNING: explosive modes use real explosions with block damage; run it far from builds.
 */
public final class RiftLabRunner {
    private static final int MATCH_TIMEOUT_TICKS = 2400, GAP_TICKS = 40, SPAWN_DISTANCE = 6;

    private static boolean running;
    private static UUID ownerId;
    private static RiftTournament.Match current;
    private static final List<BlockPos> placedBlocks = new ArrayList<>();
    private static UUID botA, botB;
    private static int matchTicks, gap, matchesRun;
    private static ServerLevel arenaLevel;
    private static Vec3 arenaCenter;

    private RiftLabRunner() {}

    public static boolean isRunning() { return running; }
    public static int matchesRun() { return matchesRun; }

    public static void start(ServerPlayer player) {
        ServerLevel level = (ServerLevel) player.level();
        if (level.dimension() == net.minecraft.world.level.Level.NETHER) {
            player.sendSystemMessage(Component.literal("Lab: run it in the Overworld (anchors do nothing in the Nether)."));
            return;
        }
        arenaLevel = level;
        ownerId = player.getUUID();
        Vec3 look = player.getLookAngle();
        Vec3 dir = new Vec3(look.x, 0, look.z);
        dir = dir.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : dir.normalize();
        arenaCenter = player.position().add(dir.scale(20.0));
        running = true; gap = GAP_TICKS; matchesRun = 0; clearBots();
        player.sendSystemMessage(Component.literal("RIFT lab started 20 blocks ahead of you. Explosions are real: "
                + "keep clear and away from builds. /rift lab stop to end."));
    }

    public static void stop(MinecraftServer server) {
        running = false;
        clearBots();
    }

    public static String status() {
        return (running ? "Lab running, " : "Lab idle, ") + matchesRun + " matches played this session.\n"
                + RiftStrategyLab.report();
    }

    private static void clearBots() {
        discard(botA); discard(botB); botA = botB = null; current = null; removeLayout();
    }

    private static void discard(UUID id) {
        if (id == null || arenaLevel == null) return;
        var e = arenaLevel.getEntity(id);
        if (e != null) e.discard();
    }

    public static void tick(MinecraftServer server) {
        if (!running) return;
        if (arenaLevel == null) { running = false; return; }
        if (botA == null) {
            if (gap-- > 0) return;
            if (!beginNextMatch()) {
                running = false;
                MinecraftServer srv = server != null ? server : arenaLevel.getServer();
                String report = "RIFT lab finished after " + matchesRun + " matches this session.\n" + RiftStrategyLab.report();
                dev.rift.command.ReportUi.broadcast(srv, "LAB RESULTS", "rift-lab-report.txt", report);
            }
            return;
        }
        matchTicks++;
        var ea = arenaLevel.getEntity(botA);
        var eb = arenaLevel.getEntity(botB);
        boolean aAlive = ea instanceof RiftCombatBot ba && ba.isAlive();
        boolean bAlive = eb instanceof RiftCombatBot bb && bb.isAlive();
        if (aAlive && bAlive && matchTicks < MATCH_TIMEOUT_TICKS) return;
        finishMatch(ea, eb, aAlive, bAlive);
    }

    private static void finishMatch(net.minecraft.world.entity.Entity ea, net.minecraft.world.entity.Entity eb,
                                    boolean aAlive, boolean bAlive) {
        boolean aWon = aAlive && !bAlive, bWon = bAlive && !aAlive;   // timeouts are draws: nobody wins or loses
        if (current != null) {
            if (ea instanceof RiftCombatBot ra && eb instanceof RiftCombatBot rb) {
                RiftStrategyLab.recordMatch(current, result(ra, aWon, bWon), result(rb, bWon, aWon));
            } else {
                // A bot entity vanished (unloaded chunk, void): record a draw so the schedule always advances.
                var draw = RiftTournament.Result.of(0, 0, matchTicks, false, false);
                RiftStrategyLab.recordMatch(current, draw, draw);
            }
            matchesRun++;
        }
        clearBots();
        gap = GAP_TICKS;
    }

    private static RiftTournament.Result result(RiftCombatBot bot, boolean won, boolean lost) {
        return new RiftTournament.Result(bot.getLabDamageDealt(), bot.getLabDamageTaken(), bot.getLabTicks(), won, lost, 0, bot.getLatencyScoreTotal());
    }

    private static boolean beginNextMatch() {
        current = RiftStrategyLab.nextMatch();
        return current != null && spawn();
    }

    private static boolean spawn() {
        BlockPos left = ground(arenaCenter.add(-SPAWN_DISTANCE, 0, 0));
        BlockPos right = ground(arenaCenter.add(SPAWN_DISTANCE, 0, 0));
        if (left == null || right == null) { broadcast(null, "Lab: no flat ground at the arena; walk somewhere open and restart."); running = false; return true; }
        RiftCombatBot x = RiftMod.RIFT_BOT.create(arenaLevel, EntitySpawnReason.COMMAND);
        RiftCombatBot y = RiftMod.RIFT_BOT.create(arenaLevel, EntitySpawnReason.COMMAND);
        if (x == null || y == null) { running = false; return true; }
        buildLayout(current.layout(), left, right);
        x.snapTo(left.getX() + 0.5, left.getY(), left.getZ() + 0.5, -90.0F, 0);
        y.snapTo(right.getX() + 0.5, right.getY(), right.getZ() + 0.5, 90.0F, 0);
        x.enterLab(current.modeA(), current.a(), y.getUUID());
        y.enterLab(current.modeB(), current.b(), x.getUUID());
        if (!arenaLevel.addFreshEntity(x) || !arenaLevel.addFreshEntity(y)) { x.discard(); y.discard(); running = false; return true; }
        botA = x.getUUID(); botB = y.getUUID(); matchTicks = 0;
        return true;
    }

    /** Deterministic terrain layouts 0..3: flat, pillars, raised platform, low walls. Cleaned up after each match. */
    private static void buildLayout(int layout, BlockPos left, BlockPos right) {
        BlockPos mid = new BlockPos((left.getX() + right.getX()) / 2, left.getY(), (left.getZ() + right.getZ()) / 2);
        switch (layout) {
            case 1 -> { put(mid.offset(0, 0, 3)); put(mid.offset(0, 1, 3)); put(mid.offset(0, 0, -3)); put(mid.offset(0, 1, -3)); }
            case 2 -> { for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) put(mid.offset(dx, 0, dz)); }
            case 3 -> { for (int dz = -3; dz <= 3; dz++) put(mid.offset(0, 0, dz)); }
            default -> { }
        }
    }

    private static void put(BlockPos p) {
        if (arenaLevel.getBlockState(p).isAir()) {
            arenaLevel.setBlockAndUpdate(p, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            placedBlocks.add(p);
        }
    }

    private static void removeLayout() {
        if (arenaLevel != null) for (BlockPos p : placedBlocks)
            if (arenaLevel.getBlockState(p).is(net.minecraft.world.level.block.Blocks.STONE))
                arenaLevel.setBlockAndUpdate(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        placedBlocks.clear();
    }

    private static BlockPos ground(Vec3 near) {
        BlockPos base = BlockPos.containing(near.x, near.y, near.z);
        for (int dy = 6; dy >= -10; dy--) {
            BlockPos p = base.offset(0, dy, 0);
            if (arenaLevel.getBlockState(p).isSolid() && arenaLevel.getBlockState(p.above()).isAir()
                    && arenaLevel.getBlockState(p.above(2)).isAir()) return p.above();
        }
        return null;
    }

    private static void broadcast(MinecraftServer server, String msg) {
        MinecraftServer s = server != null ? server : (arenaLevel != null ? arenaLevel.getServer() : null);
        if (s == null) return;
        for (String line : msg.split("\\n")) s.getPlayerList().broadcastSystemMessage(Component.literal(line), false);
    }
}

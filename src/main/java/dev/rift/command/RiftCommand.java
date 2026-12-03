package dev.rift.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import dev.rift.RiftMod;
import dev.rift.ai.RiftStrategyLab;
import dev.rift.entity.RiftCombatBot;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.entity.EntityTypeTest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class RiftCommand {
    private RiftCommand() {}

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("rift")
                        .then(Commands.literal("summon").executes(RiftCommand::summon))
                        .then(Commands.literal("status").executes(RiftCommand::status))
                        .then(Commands.literal("latency").executes(RiftCommand::latency))
                        .then(Commands.literal("lab").executes(RiftCommand::lab)
                                .then(Commands.literal("auto").executes(RiftCommand::labAuto))
                                .then(Commands.literal("stop").executes(RiftCommand::labStop)))
                        .then(Commands.literal("dismiss").executes(RiftCommand::dismiss))
                        .then(Commands.literal("mode").then(Commands.argument("mode", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestModes(builder))
                                .executes(RiftCommand::mode)))));
    }

    private static List<RiftCombatBot> owned(ServerPlayer player) {
        List<RiftCombatBot> result = new ArrayList<>();
        UUID id = player.getUUID();
        for (var level : player.level().getServer().getAllLevels())
            result.addAll(level.getEntities(EntityTypeTest.forClass(RiftCombatBot.class), b -> id.equals(b.getOwnerUuid())));
        return result;
    }

    private static int summon(CommandContext<CommandSourceStack> c) {
        if (!(c.getSource().getEntity() instanceof ServerPlayer p)) return 0;
        if (!owned(p).isEmpty()) {
            p.sendSystemMessage(Component.literal("RIFT is already summoned."));
            return 1;
        }
        ServerLevel level = (ServerLevel)p.level();
        RiftCombatBot bot = RiftMod.RIFT_BOT.create(level, EntitySpawnReason.COMMAND);
        if (bot == null) {
            p.sendSystemMessage(Component.literal("RIFT could not be created. Check latest.log."));
            return 0;
        }
        BlockPos at = p.blockPosition().relative(p.getDirection().getOpposite(), 2);
        bot.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, p.getYRot(), 0);
        bot.setOwnerUuid(p.getUUID());
        if (!level.addFreshEntity(bot)) {
            bot.discard();
            p.sendSystemMessage(Component.literal("RIFT spawn was rejected. Move to open ground and try again."));
            return 0;
        }
        p.sendSystemMessage(Component.literal("RIFT summoned. Use /rift mode auto, sword, axe, mace, crystal or cart."));
        return 1;
    }

    private static CompletableFuture<Suggestions> suggestModes(
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        for (String mode : List.of("auto", "sword", "axe", "mace", "crystal", "cart"))
            builder.suggest(mode);
        return builder.buildFuture();
    }

    private static int mode(CommandContext<CommandSourceStack> c) {
        if (!(c.getSource().getEntity() instanceof ServerPlayer p)) return 0;
        String s = StringArgumentType.getString(c, "mode").toLowerCase(java.util.Locale.ROOT);
        if (!List.of("auto", "sword", "axe", "mace", "crystal", "cart").contains(s)) {
            p.sendSystemMessage(Component.literal("Modes: auto, sword, axe, mace, crystal, cart."));
            return 0;
        }
        List<RiftCombatBot> bots = owned(p);
        if (bots.isEmpty()) {
            p.sendSystemMessage(Component.literal("No RIFT fighter found. Use /rift summon."));
            return 0;
        }
        bots.forEach(b -> b.setStyle(s));
        p.sendSystemMessage(Component.literal("RIFT mode set to " + s + "."));
        return 1;
    }

    private static int lab(CommandContext<CommandSourceStack> c) {
        if (!(c.getSource().getEntity() instanceof ServerPlayer p)) return 0;
        for (String line : dev.rift.lab.RiftLabRunner.status().split("\\n"))
            p.sendSystemMessage(Component.literal(line));
        return 1;
    }

    private static int labAuto(CommandContext<CommandSourceStack> c) {
        if (!(c.getSource().getEntity() instanceof ServerPlayer p)) return 0;
        dev.rift.lab.RiftLabRunner.start(p);
        return 1;
    }

    private static int labStop(CommandContext<CommandSourceStack> c) {
        dev.rift.lab.RiftLabRunner.stop(c.getSource().getServer());
        c.getSource().sendSystemMessage(Component.literal("RIFT lab stopped."));
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> c) {
        if (!(c.getSource().getEntity() instanceof ServerPlayer p)) return 0;
        List<RiftCombatBot> bots = owned(p);
        p.sendSystemMessage(Component.literal(bots.isEmpty() ? "RIFT is not summoned."
                : "RIFT alive. Mode: " + bots.get(0).getStyle() + ". Health: "
                + Math.ceil(bots.get(0).getHealth()) + "/20."));
        return 1;
    }

    private static int dismiss(CommandContext<CommandSourceStack> c) {
        if (!(c.getSource().getEntity() instanceof ServerPlayer p)) return 0;
        List<RiftCombatBot> bots = owned(p);
        bots.forEach(RiftCombatBot::discard);
        p.sendSystemMessage(Component.literal(bots.isEmpty() ? "RIFT was not summoned." : "RIFT dismissed."));
        return bots.isEmpty() ? 0 : 1;
    }

    /** Measured numbers only: server tick time and TPS, plus the recorded RIFT latencies. */
    private static int latency(CommandContext<CommandSourceStack> ctx) {
        var server = ctx.getSource().getServer();
        double avgMs = server.getAverageTickTimeNanos() / 1_000_000.0;
        double tps = Math.min(20.0, 1000.0 / Math.max(avgMs, 1.0));
        String text = String.format("Server: %.1f TPS (avg tick %.2f ms)%n", tps, avgMs)
                + dev.rift.ai.RiftDiagnostics.LATENCY.report()
                + "\n" + dev.rift.ai.RiftDiagnostics.switchReport()
                + dev.rift.entity.RiftSurvival.reportAll()
                + "\n" + dev.rift.ai.RiftTrace.dump(40)
                + "\nDECISION = whole bot tick processing time; CHAIN_DECIDE/QUEUE_DELAY/EXECUTE/CONFIRM = stages of one reaction. Categories with no samples have not happened yet."
                + "\nTargets (software goals, not promises): decision < 5 ms, threat evaluation < 2 ms, 500-1000 worker evaluations/s. Figures above are measured.";
        String saved = "";
        try {
            java.nio.file.Path file = java.nio.file.Path.of("rift-report.txt").toAbsolutePath();
            java.nio.file.Files.writeString(file, text);
            saved = " Also saved to " + file + ".";
        } catch (java.io.IOException | RuntimeException e) { saved = ""; }
        // One click copies the whole report to the clipboard, ready to paste into a message.
        Component button = Component.literal("[ CLICK HERE TO COPY THE WHOLE REPORT ]")
                .withStyle(net.minecraft.network.chat.Style.EMPTY
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent.CopyToClipboard(text))
                        .withColor(net.minecraft.ChatFormatting.GREEN));
        ctx.getSource().sendSystemMessage(button);
        if (!saved.isEmpty()) ctx.getSource().sendSystemMessage(Component.literal(saved.trim()));
        ctx.getSource().sendSystemMessage(Component.literal(text));
        return 1;
    }
}

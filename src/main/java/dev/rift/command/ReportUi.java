package dev.rift.command;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

/** Shared chat output for reports: a green click-to-copy line, a saved text file, then the text itself. */
public final class ReportUi {
    private ReportUi() {}

    public static Component copyButton(String label, String text) {
        return Component.literal("[ CLICK HERE TO COPY: " + label + " ]")
                .withStyle(Style.EMPTY.withClickEvent(new ClickEvent.CopyToClipboard(text)).withColor(net.minecraft.ChatFormatting.GREEN));
    }

    /** @return a short note about where the file went, or an empty string if it could not be written. */
    public static String save(String fileName, String text) {
        try {
            java.nio.file.Path file = java.nio.file.Path.of(fileName).toAbsolutePath();
            java.nio.file.Files.writeString(file, text);
            return "Also saved to " + file + ".";
        } catch (java.io.IOException | RuntimeException e) { return ""; }
    }

    /** Chat stays short: the copy button, the file note and a 3-line preview. The full text is behind the button and in the file. */
    public static void send(java.util.function.Consumer<Component> out, String label, String fileName, String text) {
        String[] lines = text.split("\\n");
        out.accept(copyButton(label, text));
        out.accept(Component.literal("Report is " + lines.length + " lines, too long for chat: click the green line above to copy it all, then paste it."));
        String note = save(fileName, text);
        if (!note.isEmpty()) out.accept(Component.literal(note));
        for (int i = 0; i < Math.min(3, lines.length); i++) out.accept(Component.literal(lines[i]));
    }

    /** Same, to everyone on the server. */
    public static void broadcast(net.minecraft.server.MinecraftServer server, String label, String fileName, String text) {
        if (server == null) return;
        send(c -> server.getPlayerList().broadcastSystemMessage(c, false), label, fileName, text);
    }
}

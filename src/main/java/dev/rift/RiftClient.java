package dev.rift;

import dev.rift.client.RiftCombatBotRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

public final class RiftClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(RiftMod.RIFT_BOT, RiftCombatBotRenderer::new);
    }
}

package dev.legion.mod;

import dev.legion.client.LegionSoldierRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

public final class LegionClient implements ClientModInitializer {
    @Override public void onInitializeClient() { EntityRendererRegistry.register(LegionMod.SOLDIER, LegionSoldierRenderer::new); }
}

package dev.rift;

import dev.rift.command.RiftCommand;
import dev.rift.entity.RiftCombatBot;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class RiftMod implements ModInitializer {
    public static final String MOD_ID = "rift";
    public static EntityType<RiftCombatBot> RIFT_BOT;

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, id("rift"));
        RIFT_BOT = net.minecraft.core.Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
                EntityType.Builder.of(RiftCombatBot::new, MobCategory.CREATURE)
                        .sized(0.6F, 1.8F).clientTrackingRange(10).updateInterval(2).build(key));
        FabricDefaultAttributeRegistry.register(RIFT_BOT, RiftCombatBot.createAttributes());
        dev.rift.ai.RiftStrategyLab.load(
                net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("rift-tournament.properties"));
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(
                dev.rift.lab.RiftLabRunner::tick);
        RiftCommand.register();
    }
}

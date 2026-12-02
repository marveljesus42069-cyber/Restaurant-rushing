package dev.legion.mod;

import dev.legion.command.LegionCommand;
import dev.legion.entity.LegionSoldier;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class LegionMod implements ModInitializer {
    public static final String MOD_ID = "legion";
    public static EntityType<LegionSoldier> SOLDIER;

    @Override
    public void onInitialize() {
        ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(MOD_ID, "soldier"));
        SOLDIER = net.minecraft.core.Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
                EntityType.Builder.of(LegionSoldier::new, MobCategory.MONSTER).sized(0.6F, 1.8F)
                        .clientTrackingRange(8).updateInterval(3).build(key));
        FabricDefaultAttributeRegistry.register(SOLDIER, LegionSoldier.createAttributes());
        LegionCommand.register();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(LegionCommand::tick);
    }
}

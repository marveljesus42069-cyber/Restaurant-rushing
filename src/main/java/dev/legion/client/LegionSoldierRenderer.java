package dev.legion.client;

import dev.legion.entity.LegionSoldier;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.ArmorModelSet;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.resources.Identifier;

public final class LegionSoldierRenderer extends MobRenderer<LegionSoldier, LegionRenderState, LegionModel> {
    private static final Identifier COMMANDER = Identifier.fromNamespaceAndPath("legion", "textures/entity/commander.png");  // black and white skin
    private static final Identifier SOLDIER = Identifier.fromNamespaceAndPath("legion", "textures/entity/soldier.png");
    private final net.minecraft.client.renderer.item.ItemModelResolver itemModelResolver;

    public LegionSoldierRenderer(EntityRendererProvider.Context context) {
        super(context, new LegionModel(context.bakeLayer(ModelLayers.PLAYER)), 0.45F);
        this.itemModelResolver = context.getItemModelResolver();
        addLayer(new ItemInHandLayer<>(this));
        addLayer(new HumanoidArmorLayer<>(this,
                ArmorModelSet.bake(ModelLayers.PLAYER_ARMOR, context.getModelSet(), HumanoidModel::new),
                context.getEquipmentRenderer()));
    }

    @Override public LegionRenderState createRenderState() { return new LegionRenderState(); }

    @Override public void extractRenderState(LegionSoldier entity, LegionRenderState state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        // Vanilla humanoid extraction: attack swing, item use, crouch, elytra and arm poses. Without it the model never animates.
        net.minecraft.client.renderer.entity.HumanoidMobRenderer.extractHumanoidRenderState(entity, state, partialTick, itemModelResolver);
        state.commander = entity.isCommander();
        state.headEquipment = entity.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
        state.chestEquipment = entity.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
        state.legsEquipment = entity.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.LEGS);
        state.feetEquipment = entity.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET);
    }

    @Override public Identifier getTextureLocation(LegionRenderState state) { return state.commander ? COMMANDER : SOLDIER; }
}

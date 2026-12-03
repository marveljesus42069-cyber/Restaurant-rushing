package dev.rift.client;

import dev.rift.entity.RiftCombatBot;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.ArmorModelSet;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.resources.Identifier;

public final class RiftCombatBotRenderer extends MobRenderer<RiftCombatBot, RiftRenderState, RiftModel> {
    private final net.minecraft.client.renderer.item.ItemModelResolver itemModelResolver;
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("rift", "textures/entity/rift.png");

    public RiftCombatBotRenderer(EntityRendererProvider.Context context) {
        super(context, new RiftModel(context.bakeLayer(ModelLayers.PLAYER)), 0.45F);
        this.itemModelResolver = context.getItemModelResolver();
        addLayer(new ItemInHandLayer<>(this));
        addLayer(new HumanoidArmorLayer<>(
                this,
                ArmorModelSet.bake(ModelLayers.PLAYER_ARMOR, context.getModelSet(), HumanoidModel::new),
                context.getEquipmentRenderer()
        ));
    }

    @Override public RiftRenderState createRenderState() { return new RiftRenderState(); }

    @Override
    public void extractRenderState(RiftCombatBot entity, RiftRenderState state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        // Vanilla humanoid extraction: attack swing, item use, crouch, elytra and arm poses. Without it the model never animates.
        net.minecraft.client.renderer.entity.HumanoidMobRenderer.extractHumanoidRenderState(entity, state, partialTick, itemModelResolver);
        state.headEquipment = entity.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
        state.chestEquipment = entity.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
        state.legsEquipment = entity.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.LEGS);
        state.feetEquipment = entity.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET);
    }

    @Override public Identifier getTextureLocation(RiftRenderState state) { return TEXTURE; }
}

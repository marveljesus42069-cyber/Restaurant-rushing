package dev.rift.client;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;

/**
 * Use the vanilla humanoid animation pipeline without replacing its limb
 * rotations. HumanoidModel handles the complete walk cycle, attack swing,
 * item use, crouch, and riding poses from the extracted entity state.
 */
public final class RiftModel extends HumanoidModel<RiftRenderState> {
    public RiftModel(ModelPart root) {
        super(root);
    }

    @Override
    public void setupAnim(RiftRenderState state) {
        super.setupAnim(state);
    }
}

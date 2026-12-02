package dev.legion.client;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;

/** Vanilla humanoid pipeline, same as RIFT: full walk, attack swing and item-use poses. Skins are standard 64x64 player skins. */
public final class LegionModel extends HumanoidModel<LegionRenderState> {
    public LegionModel(ModelPart root) { super(root); }
}

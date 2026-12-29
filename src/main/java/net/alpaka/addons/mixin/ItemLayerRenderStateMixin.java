package net.alpaka.addons.mixin;

import net.alpaka.addons.features.viewmodel.HandItemGlowFeature;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Leaves the glint off for Enchant Glow on items drawn as special models, such as a trident or a
 * shield: those are told here whether to draw themselves with the glint, unlike an item's quads
 * (see ItemFeatureRendererMixin).
 */
@Mixin(ItemStackRenderState.LayerRenderState.class)
public class ItemLayerRenderStateMixin {

    @ModifyArg(
            method = "submit",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/special/SpecialModelRenderer;submit(Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IIZI)V"),
            index = 5
    )
    private boolean alpaka$noGlintOnHandModel(boolean hasFoil) {
        return hasFoil && !HandItemGlowFeature.hidesModelGlint();
    }
}

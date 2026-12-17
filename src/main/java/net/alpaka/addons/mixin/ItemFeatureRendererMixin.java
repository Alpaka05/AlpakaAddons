package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.alpaka.addons.features.viewmodel.HandItemLightingFeature;
import net.alpaka.addons.features.viewmodel.HandItemGlowFeature;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemFeatureRenderer.class)
public abstract class ItemFeatureRendererMixin extends RenderTypeFeatureRenderer<ItemFeatureRenderer.Submit> {

    @Inject(method = "prepareSubmit", at = @At("HEAD"))
    private void alpaka$beginItem(ItemFeatureRenderer.Submit submit, CallbackInfo ci) {
        HandItemLightingFeature.beginDrawing(submit);
    }

    // Every quad goes through getVertexBuilder, a glinted one with a render type that draws the
    // glint along with the item. All of them get the swapped type. The outline pass is left alone:
    // it draws the glow color, not the item texture.
    @ModifyArg(
            method = "prepareMainSubmit",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/ItemFeatureRenderer;getVertexBuilder(Lnet/minecraft/client/renderer/rendertype/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;")
    )
    private RenderType alpaka$pickPlainBuffer(RenderType renderType) {
        return HandItemLightingFeature.pickRenderType(renderType);
    }

    // "Hide Enchant Glint" of Enchant Glow: the hand item is drawn as if it had no glint.
    @ModifyExpressionValue(
            method = "prepareMainSubmit",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/ItemFeatureRenderer$Submit;foilType()Lnet/minecraft/client/renderer/item/ItemStackRenderState$FoilType;")
    )
    private ItemStackRenderState.FoilType alpaka$hideHandItemGlint(ItemStackRenderState.FoilType foilType,
                                                                  @Local(argsOnly = true) ItemFeatureRenderer.Submit submit) {
        return foilType != ItemStackRenderState.FoilType.NONE && HandItemGlowFeature.hidesGlint(submit)
                ? ItemStackRenderState.FoilType.NONE : foilType;
    }
}

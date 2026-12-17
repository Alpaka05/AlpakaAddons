package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.photomode.PhotoModeFeature;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Photo Mode's two places in the frame: it keeps the level's depth for its depth of field, and runs
 * its filter pass (and the photo's readback) after vanilla's post effects, before the GUI.
 */
@Mixin(GameRenderer.class)
public class GameRendererPhotoModeMixin {
    /**
     * {@code consistentDepthRequired = !appliedPostEffects.isEmpty()}: without a post effect the
     * level's depth is cleared before the hand is drawn. Photo Mode's depth of field needs it, so
     * while it is on the list counts as not empty, as it would with any post effect.
     */
    @ModifyExpressionValue(
        method = "renderLevel",
        at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z")
    )
    private boolean alpaka$photoModeKeepsDepth(boolean empty) {
        return PhotoModeFeature.postEffectsEmpty(empty);
    }

    @WrapOperation(
        method = "render",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;applyPostEffects()V")
    )
    private void alpaka$photoModePass(GameRenderer renderer, Operation<Void> original) {
        original.call(renderer);
        PhotoModeFeature.afterPostEffects(renderer.mainRenderTarget());
    }
}

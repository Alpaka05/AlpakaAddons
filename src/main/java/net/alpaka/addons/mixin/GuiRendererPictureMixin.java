package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.alpaka.addons.features.tooltipimage.PictureRenderer;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Tooltip & Menu Images: the picture's own GUI renderer draws into the picture instead of the
 * screen. Every other GUI renderer, the game's included, gets the screen's target as always. An
 * optional hook ({@code alpaka.cosmetic.mixins.json}); the feature asks whether it applied before
 * it draws anything ({@link PictureRenderer}).
 */
@Mixin(GuiRenderer.class)
public class GuiRendererPictureMixin {

    @WrapOperation(
        method = "draw",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;mainRenderTarget()Lcom/mojang/blaze3d/pipeline/RenderTarget;")
    )
    private RenderTarget alpaka$pictureTarget(GameRenderer gameRenderer, Operation<RenderTarget> original) {
        RenderTarget picture = PictureRenderer.targetFor((GuiRenderer) (Object) this);
        return picture != null ? picture : original.call(gameRenderer);
    }

    /**
     * Vanilla blurs the screen's frame at a menu's blur point. A picture never asks for one, but if
     * anything on it did, the blur would land on the game's frame; it is skipped for the picture.
     */
    @WrapOperation(
        method = "draw",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;processBlurEffect()V")
    )
    private void alpaka$noBlurOnPicture(GameRenderer gameRenderer, Operation<Void> original) {
        if (PictureRenderer.targetFor((GuiRenderer) (Object) this) == null) original.call(gameRenderer);
    }
}

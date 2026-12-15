package net.alpaka.addons.mixin;

import net.alpaka.addons.features.tooltipimage.PictureRenderer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tooltip & Menu Images: a waiting picture is drawn right after the frame's GUI, before the GUI
 * renderer ends its frame. The GUI's item lighting and light map are still set up there; an item
 * drawn after them comes out lit like the world at night. An optional hook
 * ({@code alpaka.cosmetic.mixins.json}); see {@link PictureRenderer}.
 */
@Mixin(GameRenderer.class)
public class GameRendererPictureMixin {

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;endFrame()V"))
    private void alpaka$drawPictures(CallbackInfo ci) {
        PictureRenderer.drawPending();
    }
}

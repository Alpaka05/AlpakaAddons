package net.alpaka.addons.mixin;

import net.alpaka.addons.features.gallery.GalleryCapture;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Drop Gallery's picture without the HUD: taken in the frame once the world is drawn, just
 * before the HUD goes over it. Without this hook the gallery takes the picture with the HUD.
 */
@Mixin(GameRenderer.class)
public class GameRendererGalleryMixin {
    @Inject(
        method = "render",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V")
    )
    private void alpaka$galleryWorldDrawn(CallbackInfo ci) {
        GalleryCapture.onWorldDrawn(((GameRenderer) (Object) this).mainRenderTarget());
    }
}

package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import net.alpaka.addons.client.gui.GuiItemFade;
import net.alpaka.addons.features.chat.ChatBlurFeature;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Two looks at the GUI renderer, optional; the scissor clamp that keeps the game from crashing
 * stays in {@link GuiRendererMixin}.
 *
 * The blurred chat background needs the one moment when the frame holds the finished world and
 * not yet a single GUI element, with every element of the frame already extracted; the copy of
 * the frame the chat panel samples is taken there. See {@link ChatBlurFeature}. Without this hook
 * no blurred copy is ever made, and every panel falls back to its plain tint
 * ({@link ChatBlurFeature#isReady()}).
 *
 * And items marked translucent at extraction are blitted from the item atlas at that strength;
 * see {@link GuiItemFade}. Without this hook those items stay opaque; the marks are weakly held
 * and go with their frame.
 */
@Mixin(GuiRenderer.class)
public class GuiRendererCosmeticMixin {

    /**
     * Right before the elements are prepared: the panorama, which the renderer draws first of all
     * when a screen shows one, is in the frame by now, so a menu's glass blurs it too.
     */
    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;prepare()V"))
    private void alpaka$captureFrameForBlur(CallbackInfo ci) {
        ChatBlurFeature.captureFrameBeforeGui();
    }

    @ModifyArg(
        method = "submitBlitFromItemAtlas",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/state/gui/BlitRenderState;<init>(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/client/gui/render/TextureSetup;Lorg/joml/Matrix3x2fc;IIIIFFFFILnet/minecraft/client/gui/navigation/ScreenRectangle;Lnet/minecraft/client/gui/navigation/ScreenRectangle;)V"),
        index = 11
    )
    private int alpaka$fadeAtlasItem(int color, @Local(argsOnly = true) GuiItemRenderState item) {
        return GuiItemFade.atlasColor(item, color);
    }
}

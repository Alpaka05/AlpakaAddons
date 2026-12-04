package net.alpaka.addons.mixin;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.chat.ChatPeekFeature;
import net.alpaka.addons.features.chat.MenuChatFeature;
import net.alpaka.addons.features.snow.SnowOverlayRenderer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.alpaka.addons.features.guifade.GuiFadeTracker;
import net.alpaka.addons.features.inventorybackground.InventoryBackground;

@Mixin(Screen.class)
public abstract class ScreenMixin {
    @Shadow public int width;
    @Shadow public int height;

    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void onExtractBackground(GuiGraphicsExtractor graphicsExtractor, int mouseX, int mouseY, float partialTick, CallbackInfo info) {
        // Container screens only, as the option says; the main menu draws its own. It used to fall
        // behind every screen, the command wheel and the config included.
        if (AlpakaConfig.instance.inventorySnowEnabled
                && (Object) this instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) {
            SnowOverlayRenderer.render(graphicsExtractor, this.width, this.height);
        }
    }

    @Inject(method = "extractTransparentBackground", at = @At("HEAD"), cancellable = true)
    private void onExtractTransparentBackground(GuiGraphicsExtractor graphicsExtractor, CallbackInfo ci) {
        // The fade belongs to container GUIs only. Applying it to every screen also animated the
        // backdrop behind the mod's own menus and the pause screen, which draw their own panel
        // animation on top - the two together made the whole background look like it moved.
        boolean isContainer = (Object) this instanceof AbstractContainerScreen;

        float fadeFactor = 1.0f;
        if (AlpakaConfig.instance.containerBgFadeInEnabled && isContainer) {
            long elapsed = System.currentTimeMillis() - GuiFadeTracker.getGuiOpenTime();
            int duration = Math.max(10, AlpakaConfig.instance.containerBgFadeInDurationMs);
            float progress = Math.min(1.0f, (float) elapsed / (float) duration);
            fadeFactor = progress * progress;
        }

        // The player's own picture takes the tint's place; until it has loaded, the tint stays.
        if (isContainer && AlpakaConfig.instance.inventoryBackgroundEnabled
                && InventoryBackground.render(graphicsExtractor, this.width, this.height,
                        AlpakaConfig.instance.inventoryBackgroundOpacity * fadeFactor)) {
            ci.cancel();
            return;
        }

        float opacity = AlpakaConfig.instance.containerBgOpacity * fadeFactor;
        if (opacity <= 0.001f) {
            ci.cancel();
            return;
        }

        ci.cancel();
        int alpha = Math.round(255.0f * opacity);
        int color = (alpha << 24);
        graphicsExtractor.fillGradient(0, 0, this.width, this.height, color, color);
    }

    /**
     * Chat peek in a menu, and the chat open over a menu (Chat in Menus): the chat goes in after the
     * menu's content and before its tooltips, so it sits above the blur and dimming while a hovered
     * item's tooltip still comes out on top of it.
     */
    @Inject(
        method = "extractRenderStateWithTooltipAndSubtitles",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;extractDeferredElements(IIF)V")
    )
    private void alpaka$peekChatOverMenu(GuiGraphicsExtractor graphicsExtractor, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        ChatPeekFeature.renderOverMenu(graphicsExtractor, mouseX, mouseY);
        MenuChatFeature.render((Screen) (Object) this, graphicsExtractor, mouseX, mouseY, partialTick);
    }
}

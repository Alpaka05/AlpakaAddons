package net.alpaka.addons.mixin;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.guifade.GuiFadeTracker;
import net.alpaka.addons.features.inventorybackground.InventoryBackground;
import net.alpaka.addons.features.snow.SnowOverlayRenderer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * How a container screen's backdrop looks: the snow overlay, and the darkening, fade-in and picture
 * behind the menu. Looks only, so it sits in the optional config; the chat drawn over a menu stays
 * in {@link ScreenMixin}.
 */
@Mixin(Screen.class)
public abstract class ScreenCosmeticMixin {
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
        // Darkening, fade and picture are all container options. Vanilla draws this backdrop behind
        // every in-game screen (signs, books, chat, command blocks), and those keep its own gradient.
        if (!((Object) this instanceof AbstractContainerScreen)) {
            return;
        }

        float fadeFactor = 1.0f;
        if (AlpakaConfig.instance.containerBgFadeInEnabled) {
            long elapsed = System.currentTimeMillis() - GuiFadeTracker.getGuiOpenTime();
            int duration = Math.max(10, AlpakaConfig.instance.containerBgFadeInDurationMs);
            float progress = Math.min(1.0f, (float) elapsed / (float) duration);
            fadeFactor = progress * progress;
        }

        // The player's own picture takes the tint's place; until it has loaded, the tint stays.
        if (AlpakaConfig.instance.inventoryBackgroundEnabled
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
}

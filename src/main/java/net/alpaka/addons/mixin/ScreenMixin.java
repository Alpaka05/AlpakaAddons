package net.alpaka.addons.mixin;

import net.alpaka.addons.client.gui.MenuMouse;
import net.alpaka.addons.features.chat.ChatPeekFeature;
import net.alpaka.addons.features.chat.MenuChatFeature;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The chat drawn over a menu. Required, unlike the backdrop's looks in {@link ScreenCosmeticMixin}:
 * HudMixin keeps the HUD's own chat away while the chat is open over a menu, so without this hook
 * the player would type into a chat that is drawn nowhere.
 */
@Mixin(Screen.class)
public abstract class ScreenMixin {
    /**
     * Chat peek in a menu, and the chat open over a menu (Chat in Menus): the chat goes in after the
     * menu's content and before its tooltips, so it sits above the blur and dimming while a hovered
     * item's tooltip still comes out on top of it.
     */
    @Inject(
        method = "extractRenderStateWithTooltipAndSubtitles",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;extractDeferredElements()V")
    )
    private void alpaka$peekChatOverMenu(GuiGraphicsExtractor graphicsExtractor, CallbackInfo ci) {
        Screen self = (Screen) (Object) this;
        Runnable chat = () -> {
            ChatPeekFeature.renderOverMenu(graphicsExtractor);
            MenuChatFeature.render(self, graphicsExtractor);
        };
        // The mod's own windows over the menu lie over the chat too.
        if (MenuMouse.covered(self)) {
            graphicsExtractor.extractWithoutMouse(chat);
        } else {
            chat.run();
        }
    }
}

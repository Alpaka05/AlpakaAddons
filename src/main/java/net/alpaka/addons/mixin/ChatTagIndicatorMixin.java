package net.alpaka.addons.mixin;

import net.alpaka.addons.features.chat.ChatBubbles;
import net.minecraft.client.multiplayer.chat.GuiMessageTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Chat Bubbles leave out vanilla's message tag bar, the grey "System" strip left of every line.
 * Hypixel's chat comes as system messages, so every line has one, and next to a bubble it stuck
 * out half over the bubble's edge. The bubble already shows where a message starts and ends. The
 * tag's icon (an edited message) is drawn elsewhere and stays.
 */
@Mixin(targets = {
        "net.minecraft.client.gui.components.ChatComponent$DrawingBackgroundGraphicsAccess",
        "net.minecraft.client.gui.components.ChatComponent$DrawingFocusedGraphicsAccess"
})
public class ChatTagIndicatorMixin {
    // remap = false: Mixin refuses remappable members in a mixin with more than one target;
    // 26.x is unobfuscated, so there is nothing to remap.
    @Inject(method = "handleTag", at = @At("HEAD"), cancellable = true, remap = false)
    private void alpaka$noTagBarBesideBubbles(int x0, int y0, int x1, int y1, float opacity, GuiMessageTag tag, CallbackInfo ci) {
        if (ChatBubbles.isEnabled()) ci.cancel();
    }
}

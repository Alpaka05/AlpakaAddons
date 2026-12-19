package net.alpaka.addons.mixin;

import net.alpaka.addons.features.chat.ChatOpenAnimation;
import net.alpaka.addons.features.chat.ChatSearchFeature;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * How the chat screen's input bar looks: the Opening Animation's slide and the chat search's tint.
 * Optional; the chat screen's clicks, keys and sending stay in {@link ChatScreenMixin}.
 *
 * The slide's push and pop are hooked before and after the same call, so the two of a pair find
 * that call or miss it together: the pose is never pushed without being popped. Without the start
 * hook the animation never starts and the chat opens as in vanilla ({@link ChatOpenAnimation#progress}
 * stays at 1).
 */
@Mixin(ChatScreen.class)
public class ChatScreenCosmeticMixin {
    /** Whether this chat screen has been set up once; a resize runs init again, which is no new opening. */
    @Unique private boolean alpaka$opened;

    @Inject(method = "init", at = @At("HEAD"))
    private void alpaka$startOpenAnimation(CallbackInfo ci) {
        if (this.alpaka$opened) return;
        this.alpaka$opened = true;
        ChatOpenAnimation.onOpen();
    }

    /**
     * Opening Animation: the input bar and the text in it are drawn shifted down by the part of the
     * slide still to go, so the bar rises from below the screen's bottom edge as the chat unrolls.
     * The bar is the screen's first fill; the input box is drawn by the screen's own pass.
     */
    @Inject(method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V", ordinal = 0))
    private void alpaka$lowerInputBar(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        this.alpaka$pushInputSlide(graphics);
    }

    @Inject(method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V", ordinal = 0, shift = At.Shift.AFTER))
    private void alpaka$restoreAfterInputBar(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        graphics.pose().popMatrix();
    }

    @Inject(method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V"))
    private void alpaka$lowerInputBox(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        this.alpaka$pushInputSlide(graphics);
    }

    @Inject(method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", shift = At.Shift.AFTER))
    private void alpaka$restoreAfterInputBox(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        graphics.pose().popMatrix();
    }

    /** Always pushes, so the matching pop after the draw is unconditional. */
    @Unique
    private void alpaka$pushInputSlide(GuiGraphicsExtractor graphics) {
        graphics.pose().pushMatrix();
        float rest = 1.0f - ChatOpenAnimation.progress();
        // The bar is 14 pixels from the bottom edge to its top: that far down, it is just out of sight.
        if (rest > 0.0f) graphics.pose().translate(0.0f, rest * 14.0f);
    }

    /**
     * The input bar's background takes the accent while searching.
     *
     * Pinned to the first fill: in 26.2 it is the only one the method itself makes (the chat lines
     * and suggestions fill inside their own methods, out of this injector's reach), so nothing else
     * turns accent today - the ordinal keeps it that way should vanilla add another fill here.
     */
    @ModifyArg(
            method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V", ordinal = 0),
            index = 4
    )
    private int alpaka$tintSearchBar(int color) {
        return ChatSearchFeature.isSearching() ? ChatSearchFeature.barColor() : color;
    }
}

package net.alpaka.addons.mixin;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.dungeon.terminal.TerminalOverlay;
import net.alpaka.addons.features.itemvalue.ItemValuePopup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A menu's slot as it is drawn, which since 26.4 is a widget of its own.
 *
 * The item the Item Value popup is open on keeps its tooltip to itself: the popup opens beside the
 * mouse, which is still on the item, and the tooltip would cover it. And the terminal solvers draw
 * on the vanilla chest here (see TerminalOverlay); skipped while their master is off.
 */
@Mixin(SlotWidget.class)
public abstract class SlotWidgetMixin extends AbstractWidget {
    @Shadow @Final protected static Identifier SLOT_HIGHLIGHT_FRONT_SPRITE;
    @Shadow @Final private Slot slot;

    @Shadow protected abstract void extractSlotHighlight(GuiGraphicsExtractor graphics, Identifier highlightSprite);

    private SlotWidgetMixin(int x, int y, int width, int height, Component message) {
        super(x, y, width, height, message);
    }

    @Inject(method = "extractTooltipForNextRenderPass", at = @At("HEAD"), cancellable = true)
    private void alpaka$noTooltipUnderItemValue(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        Screen screen = Minecraft.getInstance().gui.screen();
        if (screen != null && ItemValuePopup.hidesTooltipOf(screen, this.slot.getItem())) ci.cancel();
    }

    /**
     * Between the back of the slot's highlight and its item: a solution fill. Cancelled to leave the
     * item out (Hide Other Items), with the front of the highlight drawn all the same.
     */
    @Inject(method = "extractWidgetRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/inventory/SlotWidget;extractSlotHighlight(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/resources/Identifier;)V",
            ordinal = 0, shift = At.Shift.AFTER), cancellable = true)
    private void alpaka$terminalUnderSlot(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        AbstractContainerScreen<?> screen = this.alpaka$terminalScreen();
        if (screen == null) return;
        this.alpaka$pushMenuPose(graphics);
        boolean hidden = TerminalOverlay.underSlot(screen, graphics, this.slot);
        graphics.pose().popMatrix();
        if (hidden) {
            this.extractSlotHighlight(graphics, SLOT_HIGHLIGHT_FRONT_SPRITE);
            ci.cancel();
        }
    }

    /** Over a slot's item, under the front of its highlight: labels and marks. An empty slot with an icon ends in its own call. */
    @Inject(method = "extractWidgetRenderState", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/inventory/SlotWidget;extractSlotHighlight(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/resources/Identifier;)V", ordinal = 1),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/inventory/SlotWidget;extractSlotHighlight(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/resources/Identifier;)V", ordinal = 2)
    })
    private void alpaka$terminalOverSlot(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        AbstractContainerScreen<?> screen = this.alpaka$terminalScreen();
        if (screen == null) return;
        this.alpaka$pushMenuPose(graphics);
        TerminalOverlay.overSlot(screen, graphics, this.slot);
        graphics.pose().popMatrix();
    }

    /** The open menu while the terminal solvers are on, else null. */
    @Unique
    private AbstractContainerScreen<?> alpaka$terminalScreen() {
        if (!AlpakaConfig.instance.terminalSolversEnabled) return null;
        return Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?> screen ? screen : null;
    }

    /** The overlay draws at the slot's place in its menu; the widget stands at its place on the screen. */
    @Unique
    private void alpaka$pushMenuPose(GuiGraphicsExtractor graphics) {
        graphics.pose().pushMatrix();
        graphics.pose().translate(this.getX() + 1 - this.slot.x, this.getY() + 1 - this.slot.y);
    }
}

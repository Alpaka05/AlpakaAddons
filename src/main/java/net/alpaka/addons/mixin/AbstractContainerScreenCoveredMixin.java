package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.client.gui.MenuMouse;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No key acts on a slot under one of the mod's own windows (see {@link MenuMouse}): the menu asks
 * the mouse itself which slot a number key or the drop key is meant for, and would move or throw
 * an item the player cannot see. Required, since it is about what a key does. Only ever does less.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenCoveredMixin {
    @Inject(method = "getSlotWidgetToMove", at = @At("HEAD"), cancellable = true)
    private void alpaka$noSwapUnderWindow(CallbackInfoReturnable<SlotWidget> cir) {
        if (MenuMouse.covered((AbstractContainerScreen<?>) (Object) this)) cir.setReturnValue(null);
    }

    @WrapOperation(method = "keyPressed", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;getHoveredSlot()Lnet/minecraft/client/gui/components/inventory/SlotWidget;"))
    private SlotWidget alpaka$noKeyUnderWindow(AbstractContainerScreen<?> screen, Operation<SlotWidget> original) {
        return MenuMouse.covered(screen) ? null : original.call(screen);
    }

    /**
     * Nor on the slot the keyboard has the focus on, which is the one clicked last: Enter or space
     * would click it again under the window.
     */
    @Inject(method = "getFocusedSlotWidget", at = @At("HEAD"), cancellable = true)
    private void alpaka$noFocusUnderWindow(CallbackInfoReturnable<SlotWidget> cir) {
        if (MenuMouse.covered((AbstractContainerScreen<?>) (Object) this)) cir.setReturnValue(null);
    }

    /** The menu is drawn without a mouse then, and the item on the cursor would stick to the screen's corner. */
    @Inject(method = "extractCarriedItem", at = @At("HEAD"), cancellable = true)
    private void alpaka$noCarriedItemUnderWindow(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (MenuMouse.covered((AbstractContainerScreen<?>) (Object) this)) ci.cancel();
    }
}

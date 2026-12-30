package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.dungeon.terminal.TerminalOverlay;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where the terminal solvers may refuse the player's own click on the vanilla chest (see
 * TerminalOverlay; what they draw is in {@link SlotWidgetMixin}). A refused click is dropped before
 * vanilla does anything with it, so nothing is sent and the menu is not touched; it is never turned
 * into a different click. A click let through is recorded once it went to the server. All of it is
 * skipped while the Terminal Solvers master is off.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin {

    /**
     * Every click path of the screen ends here, the mouse's and since 26.4 the keyboard's too; a
     * refused terminal click stops before anything happens.
     */
    @Inject(method = "slotClicked", at = @At("HEAD"), cancellable = true)
    private void alpaka$terminalClickGuard(SlotWidget widget, int slotId, int button, ContainerInput input, CallbackInfo ci) {
        if (!AlpakaConfig.instance.terminalSolversEnabled) return;
        Slot slot = widget == null ? null : widget.slot();
        if (!TerminalOverlay.allowSlotClick((AbstractContainerScreen<?>) (Object) this, slot, slotId, button, input)) {
            ci.cancel();
        }
    }

    /**
     * Right after the click went to the server and vanilla handled it on the client: the session
     * records it and notes what the slot holds now. Only reached when the click really went out -
     * a cancel at HEAD, or another mod's cancel before the call, skips it. Observes only.
     */
    @Inject(method = "slotClicked", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;handleContainerInput(IIILnet/minecraft/world/inventory/ContainerInput;Lnet/minecraft/world/entity/player/Player;)V",
            shift = At.Shift.AFTER))
    private void alpaka$terminalClickSent(SlotWidget widget, int slotId, int button, ContainerInput input, CallbackInfo ci) {
        if (!AlpakaConfig.instance.terminalSolversEnabled) return;
        TerminalOverlay.afterSlotClickSent((AbstractContainerScreen<?>) (Object) this);
    }

    /**
     * The release of a shift double click shift-clicks every slot holding the same item as the one
     * shift-clicked last; the same for a double press of the select key. In a terminal none of those
     * is sent while the Click Rate Guard is on: they are clicks on cells the player never aimed at,
     * all within one tick. Only ever sends less.
     */
    @WrapOperation(method = "handleDoublePress", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;slotClicked(Lnet/minecraft/client/gui/components/inventory/SlotWidget;IILnet/minecraft/world/inventory/ContainerInput;)V"))
    private void alpaka$terminalNoShiftCollect(AbstractContainerScreen<?> screen, SlotWidget widget, int slotId, int button,
                                               ContainerInput input, Operation<Void> original) {
        if (AlpakaConfig.instance.terminalSolversEnabled && input == ContainerInput.QUICK_MOVE
                && !TerminalOverlay.allowShiftCollect(screen)) {
            return;
        }
        original.call(screen, widget, slotId, button, input);
    }
}

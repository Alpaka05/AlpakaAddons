package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.skyblockinventory.SkyblockInventory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * SkyBlock Inventory's hidden offhand: its slot is neither drawn nor found under the mouse or
 * reached with the keyboard, so it cannot be clicked, dragged over or swapped into while the pet
 * sits there. Here and not with the looks, since a hidden slot that still took clicks would move
 * items unseen.
 */
@Mixin(SlotWidget.class)
public abstract class SlotWidgetHiddenMixin {
    @WrapOperation(method = {"isActive", "extractWidgetRenderState", "extractTooltipForNextRenderPass"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/Slot;isActive()Z"))
    private boolean alpaka$hideSlot(Slot slot, Operation<Boolean> original) {
        return original.call(slot)
                && !(Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?> screen
                        && SkyblockInventory.hidesSlot(screen, slot));
    }
}

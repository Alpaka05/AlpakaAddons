package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.skyblockinventory.SkyblockInventory;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * SkyBlock Inventory's hidden crafting grid and offhand: their slots are neither drawn nor found
 * under the mouse, so they cannot be clicked, dragged over or swapped into while their background is
 * covered or the pet sits there. Here and not with the looks, since a hidden slot that still took
 * clicks would move items unseen.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenCraftingGridMixin {

    @WrapOperation(method = {"extractSlots", "getHoveredSlot"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/Slot;isActive()Z"))
    private boolean alpaka$hideCraftingGrid(Slot slot, Operation<Boolean> original) {
        return original.call(slot) && !SkyblockInventory.hidesSlot((AbstractContainerScreen<?>) (Object) this, slot);
    }
}

package net.alpaka.addons.mixin;

import net.alpaka.addons.features.skyblockinventory.SkyblockInventory;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** SkyBlock Inventory's hidden crafting grid: its "Crafting" title goes with it. */
@Mixin(InventoryScreen.class)
public abstract class InventoryScreenCraftingLabelMixin {

    @Inject(method = "extractLabels", at = @At("HEAD"), cancellable = true)
    private void alpaka$hideCraftingLabel(GuiGraphicsExtractor graphics, int mouseX, int mouseY, CallbackInfo ci) {
        if (SkyblockInventory.hidesCrafting((InventoryScreen) (Object) this)) ci.cancel();
    }
}

package net.alpaka.addons.mixin;

import net.alpaka.addons.features.itemprotection.ItemProtectionFeature;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Item Protection: a click that would throw a protected item, drop it outside the menu or hand it
 * to a shop, Salvage, Trades or the Auction House is dropped before vanilla handles it. Nothing is
 * sent and the menu is not touched; only ever sends less.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenItemProtectionMixin {

    @Inject(method = "slotClicked(Lnet/minecraft/world/inventory/Slot;IILnet/minecraft/world/inventory/ContainerInput;)V", at = @At("HEAD"), cancellable = true)
    private void alpaka$protectItems(Slot slot, int slotId, int button, ContainerInput input, CallbackInfo ci) {
        if (!ItemProtectionFeature.allowSlotClick((AbstractContainerScreen<?>) (Object) this, slot, slotId, button, input)) ci.cancel();
    }
}

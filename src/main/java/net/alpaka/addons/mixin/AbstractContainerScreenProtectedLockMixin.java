package net.alpaka.addons.mixin;

import net.alpaka.addons.features.itemprotection.ItemProtectionFeature;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Item Protection's padlock over a protected item's slot. Looks only. */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenProtectedLockMixin {

    @Inject(method = "extractSlot", at = @At("RETURN"))
    private void alpaka$protectedLock(GuiGraphicsExtractor graphics, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        ItemProtectionFeature.drawLock(graphics, slot);
    }
}

package net.alpaka.addons.mixin;

import net.alpaka.addons.features.itemnotes.ItemNotesFeature;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Item Notes' dot on the corner of the slot of an item with a note, drawn before the item so the
 * item stays on top of it. Looks only.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenItemNoteMixin {

    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void alpaka$itemNoteMark(GuiGraphicsExtractor graphics, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        ItemNotesFeature.drawMark(graphics, slot);
    }
}

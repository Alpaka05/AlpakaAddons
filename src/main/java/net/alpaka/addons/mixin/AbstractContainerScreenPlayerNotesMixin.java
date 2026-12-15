package net.alpaka.addons.mixin;

import net.alpaka.addons.features.playernotes.PartyFinderNotes;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Player Notes' tag symbol on a Party Finder group with a noted member. Looks only. */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenPlayerNotesMixin {

    @Inject(method = "extractSlot", at = @At("RETURN"))
    private void alpaka$playerNoteBadge(GuiGraphicsExtractor graphics, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        PartyFinderNotes.drawBadge(graphics, slot);
    }
}

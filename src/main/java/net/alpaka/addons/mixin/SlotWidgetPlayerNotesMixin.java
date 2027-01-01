package net.alpaka.addons.mixin;

import net.alpaka.addons.features.playernotes.PartyFinderNotes;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Player Notes' tag symbol on a Party Finder group with a noted member. Looks only. */
@Mixin(SlotWidget.class)
public abstract class SlotWidgetPlayerNotesMixin extends AbstractWidget {
    @Shadow @Final private Slot slot;

    private SlotWidgetPlayerNotesMixin(int x, int y, int width, int height, Component message) {
        super(x, y, width, height, message);
    }

    @Inject(method = "extractWidgetRenderState", at = @At("RETURN"))
    private void alpaka$playerNoteBadge(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        // The symbol is drawn at the slot's place in its menu.
        graphics.pose().pushMatrix();
        graphics.pose().translate(this.getX() + 1 - this.slot.x, this.getY() + 1 - this.slot.y);
        PartyFinderNotes.drawBadge(graphics, this.slot);
        graphics.pose().popMatrix();
    }
}

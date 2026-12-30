package net.alpaka.addons.mixin;

import net.alpaka.addons.features.itemprotection.ItemProtectionFeature;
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

/** Item Protection's padlock over a protected item's slot. Looks only. */
@Mixin(SlotWidget.class)
public abstract class SlotWidgetProtectedLockMixin extends AbstractWidget {
    @Shadow @Final private Slot slot;

    private SlotWidgetProtectedLockMixin(int x, int y, int width, int height, Component message) {
        super(x, y, width, height, message);
    }

    /** Right after the item and its count, under the front of the slot's highlight. */
    @Inject(method = "extractWidgetRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;itemDecorations(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;IILjava/lang/String;)V",
            shift = At.Shift.AFTER))
    private void alpaka$protectedLock(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        // The lock is drawn at the slot's place in its menu.
        graphics.pose().pushMatrix();
        graphics.pose().translate(this.getX() + 1 - this.slot.x, this.getY() + 1 - this.slot.y);
        ItemProtectionFeature.drawLock(graphics, this.slot);
        graphics.pose().popMatrix();
    }
}

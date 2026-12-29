package net.alpaka.addons.mixin;

import net.alpaka.addons.features.storagepreview.StoragePreviewFreeze;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While a Storage Preview is pinned with the freeze key, the menu's own tooltips stay hidden. */
@Mixin(SlotWidget.class)
public abstract class SlotWidgetStoragePreviewMixin {
    @Inject(method = "extractTooltipForNextRenderPass", at = @At("HEAD"), cancellable = true)
    private void alpaka$hideUnderPinnedPreview(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (StoragePreviewFreeze.hidesMenuTooltips(Minecraft.getInstance().gui.screen())) ci.cancel();
    }
}

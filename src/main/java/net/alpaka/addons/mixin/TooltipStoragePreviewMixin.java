package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.storagepreview.StoragePreviewFeature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;

/**
 * Gives a backpack or ender chest icon in the Storage menu the remembered content as its tooltip
 * image. Only how the tooltip looks; see {@link StoragePreviewFeature}. This is where a slot's
 * tooltip is made from its item.
 */
@Mixin(Tooltip.class)
public abstract class TooltipStoragePreviewMixin {
    @WrapOperation(
            method = "createForItem(Ljava/util/List;Lnet/minecraft/network/chat/Component;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/client/gui/components/Tooltip;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;getTooltipImage()Ljava/util/Optional;")
    )
    private static Optional<TooltipComponent> alpaka$storagePreview(ItemStack stack, Operation<Optional<TooltipComponent>> original) {
        Optional<TooltipComponent> image = original.call(stack);
        return Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?> screen
                ? StoragePreviewFeature.tooltipImage(screen, stack, image) : image;
    }
}

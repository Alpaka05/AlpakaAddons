package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.alpaka.addons.utils.SkyblockUtils;
import net.minecraft.client.gui.components.Tooltip;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * An item's tooltip keeps its lines on SkyBlock. Since 26.4 a menu breaks each of them at 170
 * pixels unless the item says otherwise, which cut Hypixel's longer lines and the mod's price lines
 * in two, though both are laid out line by line.
 */
@Mixin(Tooltip.class)
public abstract class TooltipLinesMixin {
    @ModifyExpressionValue(
            method = "createForItem(Ljava/util/List;Lnet/minecraft/network/chat/Component;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/client/gui/components/Tooltip;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/component/TooltipDisplay;splitLines()Z")
    )
    private static boolean alpaka$keepLines(boolean split) {
        return split && !SkyblockUtils.isOnSkyblock();
    }
}

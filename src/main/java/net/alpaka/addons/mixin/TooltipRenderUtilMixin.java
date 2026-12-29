package net.alpaka.addons.mixin;

import net.alpaka.addons.features.resourcepack.OriginalTextures;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The tooltip frames Hypixel's pack has for each rarity; see OriginalTextures. */
@Mixin(TooltipRenderUtil.class)
public class TooltipRenderUtilMixin {
    @ModifyVariable(method = "extractTooltipBackground", at = @At("HEAD"), argsOnly = true)
    private static @Nullable Identifier alpaka$originalTooltip(@Nullable Identifier style) {
        return OriginalTextures.tooltipStyle(style);
    }
}

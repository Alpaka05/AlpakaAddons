package net.alpaka.addons.mixin;

import net.alpaka.addons.features.tooltipimage.TooltipImageFeature;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Tooltip & Menu Images: notes the tooltip the screen draws, lines and style exactly as they reach
 * the screen, other mods' lines included, so the picture shows the same tooltip. An optional hook
 * ({@code alpaka.cosmetic.mixins.json}): without it the picture builds the tooltip from the item,
 * as the menu would.
 */
@Mixin(GuiGraphicsExtractor.class)
public abstract class GuiGraphicsExtractorTooltipImageMixin {

    @Inject(method = "tooltip(Lnet/minecraft/client/gui/Font;Ljava/util/List;IILnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;Lnet/minecraft/resources/Identifier;Z)V",
            at = @At("HEAD"))
    private void alpaka$noteTooltip(Font font, List<ClientTooltipComponent> lines, int x, int y, ClientTooltipPositioner positioner,
                                    Identifier style, boolean extraSpaceAfterFirstLine, CallbackInfo ci) {
        TooltipImageFeature.onTooltipDrawn(font, lines, style, extraSpaceAfterFirstLine);
    }
}

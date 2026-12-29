package net.alpaka.addons.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Optional;

/**
 * A tooltip whose first line is the title of the ones under it, with vanilla's small gap between
 * the two. Vanilla only leaves that gap when it is told after how many lines, and since 26.4 the
 * call that takes components has no parameter for it.
 */
public final class TitledTooltip {
    private TitledTooltip() {}

    public static void show(GuiGraphicsExtractor graphics, Font font, List<Component> lines, int x, int y) {
        graphics.setTooltipForNextFrame(font, lines.stream().map(Component::getVisualOrderText).toList(), Optional.empty(),
                DefaultTooltipPositioner.INSTANCE, x, y, false, null, 1);
    }
}

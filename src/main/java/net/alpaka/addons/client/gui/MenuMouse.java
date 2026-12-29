package net.alpaka.addons.client.gui;

import net.alpaka.addons.features.chestvalue.ChestValuePanel;
import net.alpaka.addons.features.itemvalue.ItemValuePopup;
import net.alpaka.addons.features.skyblockinventory.SkyblockInventory;
import net.alpaka.addons.features.storagepreview.StoragePreviewFreeze;
import net.alpaka.addons.mixin.AbstractContainerScreenAccessor;
import net.alpaka.addons.mixin.AbstractRecipeBookScreenAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

/**
 * The mouse as a menu gets to see it. With the mouse on one of the mod's own windows over the menu
 * - the Item Value popup, the Chest Value panel, a frozen Storage Preview - the menu is told the
 * mouse is nowhere: the slot under the window neither lights up nor shows its tooltip through it,
 * and no key acts on it.
 *
 * Until 26.3 handing the menu a mouse position off the screen did all of that. Since 26.4 the menu
 * draws with the position in {@link GuiGraphicsExtractor} but asks the mouse itself which slot a
 * key is meant for, so both are answered from here ({@code ScreenItemValueMixin} and
 * {@code AbstractContainerScreenCoveredMixin}).
 */
public final class MenuMouse {
    /** Off every screen, for the mod's own drawing in a covered menu. */
    private static final int NOWHERE = -10000;

    private MenuMouse() {}

    /** Whether one of the mod's windows lies between the mouse and this screen. */
    public static boolean covered(Screen screen) {
        return ItemValuePopup.coversMouse(screen) || ChestValuePanel.coversMouse(screen)
                || StoragePreviewFreeze.coversMouse(screen);
    }

    public static int x(Screen screen, GuiGraphicsExtractor graphics) {
        return covered(screen) ? NOWHERE : graphics.mouseX();
    }

    public static int y(Screen screen, GuiGraphicsExtractor graphics) {
        return covered(screen) ? NOWHERE : graphics.mouseY();
    }

    /** The slot under the mouse, null for none or while the menu is covered there. */
    public static Slot hoveredSlot(AbstractContainerScreen<?> screen) {
        if (covered(screen)) return null;
        AbstractContainerScreenAccessor menu = (AbstractContainerScreenAccessor) screen;
        SlotWidget widget = menu.alpaka$getHoveredSlot();
        if (widget != null) return widget.slot();
        // Vanilla finds no slot under the mouse once Tab, an arrow, Enter or space was pressed, and a
        // key of the mod's may be one of those. Then the slot is found by its place alone.
        Minecraft mc = Minecraft.getInstance();
        if (!mc.getLastInputType().isKeyboard() || screen instanceof DrawsNoSlots) return null;
        if (screen instanceof AbstractRecipeBookScreenAccessor book && book.alpaka$recipeBook().isVisible()
                && book.alpaka$recipeBook().isWidthTooNarrow()) return null;
        double x = mc.mouseHandler.getScaledXPos(mc.getWindow()) - menu.alpaka$leftPos();
        double y = mc.mouseHandler.getScaledYPos(mc.getWindow()) - menu.alpaka$topPos();
        for (Slot slot : screen.getMenu().slots) {
            if (slot.isActive() && !SkyblockInventory.hidesSlot(screen, slot)
                    && x >= slot.x - 1 && x < slot.x + 17 && y >= slot.y - 1 && y < slot.y + 17) return slot;
        }
        return null;
    }
}

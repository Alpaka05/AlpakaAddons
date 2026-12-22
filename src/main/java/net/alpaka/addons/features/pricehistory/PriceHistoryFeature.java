package net.alpaka.addons.features.pricehistory;

import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.client.AlpakaKeyBinds;
import net.alpaka.addons.client.AlpakaKeyCategory;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.mixin.AbstractContainerScreenAccessor;
import net.alpaka.addons.utils.TextInputFocus;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * The Price History key: pressed over an item in any menu - the inventory, a chest, the Auction
 * House - it opens {@link PriceHistoryPopup} with that item's price graph. Pressed again over the
 * same item, or over nothing, it closes it; over another item it moves to that one.
 *
 * The key is unbound until the player picks one in the feature's settings in the config menu.
 * It is read from the menu's own key presses, since a key mapping hears nothing while a screen is
 * open, so a key bound to a mouse button works through the menu's clicks the same way. Typing into a
 * menu's text field, a search or an anvil, never opens the popup.
 *
 * Nothing here sends anything to the server: the popup only reads the item it was opened on.
 */
public final class PriceHistoryFeature {
    private PriceHistoryFeature() {}

    public static KeyMapping KEY;

    private static final net.alpaka.addons.client.gui.SwallowedRelease RELEASE = new net.alpaka.addons.client.gui.SwallowedRelease();

    public static void register() {
        KEY = AlpakaKeyBinds.register(new KeyMapping("key.alpaka.price_history", InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(), AlpakaKeyCategory.CATEGORY));
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?>)) return;
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) -> {
                if (KEY.matches(event)) return !keyPressed(s);
                // Escape closes the popup, and only the popup.
                if (event.isEscape() && PriceHistoryPopup.isOpenIn(s)) {
                    PriceHistoryPopup.close();
                    return false;
                }
                return true;
            });
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> {
                if (KEY.matchesMouse(event)) {
                    if (!keyPressed(s)) return true;
                    RELEASE.swallowed(s, event.button());
                    return false;
                }
                return !PriceHistoryPopup.mouseClicked(s, event.x(), event.y(), event.button());
            });
            ScreenMouseEvents.allowMouseRelease(screen).register((s, event) ->
                    !RELEASE.takes(s, event.button()) && !PriceHistoryPopup.mouseReleased(s, event.button()));
            ScreenMouseEvents.allowMouseDrag(screen).register((s, event, dx, dy) -> !PriceHistoryPopup.mouseDragged(s, event.button()));
            ScreenMouseEvents.allowMouseScroll(screen).register((s, mx, my, h, v) -> !PriceHistoryPopup.mouseScrolled(s, mx, my));
            ScreenEvents.remove(screen).register(s -> {
                RELEASE.removed(s);
                PriceHistoryPopup.screenRemoved(s);
            });
        });
    }

    /** Whether a key repeating is the Price History key held down in a menu, which acts once per press only. */
    public static boolean swallowsRepeat(net.minecraft.client.input.KeyEvent event) {
        if (KEY == null || !AlpakaConfig.instance.marketPriceHistoryEnabled || !KEY.matches(event)) return false;
        Screen screen = Minecraft.getInstance().gui.screen();
        return screen instanceof AbstractContainerScreen<?> && !TextInputFocus.isTyping(screen);
    }

    /** The key in a menu. True when it opened, moved or closed the popup, so the menu does not get it too. */
    static boolean keyPressed(Screen screen) {
        if (!AlpakaConfig.instance.marketPriceHistoryEnabled) return false;
        if (TextInputFocus.isTyping(screen)) return false;
        ItemStack hovered = hovered(screen);
        if (hovered.isEmpty() || PriceHistoryPopup.shows(screen, hovered)) {
            if (!PriceHistoryPopup.isOpen()) return false;
            PriceHistoryPopup.close();
            return true;
        }
        Minecraft mc = Minecraft.getInstance();
        PriceHistoryPopup.open(screen, hovered, mc.mouseHandler.getScaledXPos(mc.getWindow()), mc.mouseHandler.getScaledYPos(mc.getWindow()));
        return true;
    }

    /** For the screenshot tour: the key pressed in the open menu, with the mouse where it is. */
    public static void devPress() {
        Screen screen = Minecraft.getInstance().gui.screen();
        if (screen != null) keyPressed(screen);
    }

    /** The item under the mouse: the slot of a vanilla menu. Empty while the mouse is over the popup itself. */
    static ItemStack hovered(Screen screen) {
        if (screen instanceof AbstractContainerScreen<?> container) {
            Slot slot = ((AbstractContainerScreenAccessor) container).alpaka$hoveredSlot();
            if (slot != null && slot.hasItem()) return slot.getItem();
        }
        return ItemStack.EMPTY;
    }
}

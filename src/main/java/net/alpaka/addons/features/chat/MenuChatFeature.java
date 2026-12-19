package net.alpaka.addons.features.chat;

import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.client.hud.HudBounds;
import net.alpaka.addons.compat.MacOSInputFixesCompat;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.mixin.AbstractContainerScreenAccessor;
import net.alpaka.addons.utils.TextInputFocus;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * Chat in Menus: the chat key (T) or the command key (/) opens the chat on top of an open menu, and
 * what is typed there is sent with Enter while the menu stays open.
 *
 * Vanilla can only have one screen, so opening its chat would close the menu - on the client, while
 * the server keeps it open. Here the menu stays the game's screen and a {@link MenuChatScreen} rides
 * along with it: drawn over the menu where Chat Peek draws the chat, and handed the keyboard before
 * anything else sees it. Nothing about the menu changes on the server; it only hears the message.
 *
 * ### While it is open
 *
 * Every key goes to the chat and nowhere else, so a typed q drops nothing, a number swaps no item
 * and e does not close the menu - the hook in KeyboardHandler takes them before the menu, its key
 * mappings and other mods' key handlers. Only F1 to F24 pass, for screenshots and the like. Escape
 * closes the chat alone, Enter sends and closes it. The mouse is the chat's where the chat has
 * something under it (the input line, a suggestion, a tab, a clickable line) and the menu's
 * everywhere else, so items can still be moved while a line is half typed. The wheel scrolls the
 * chat, as it does while peeking.
 *
 * When the menu goes away under it - the server closes it, or opens another menu in its place -
 * the chat moves on to the next menu, or closes and keeps what was typed as vanilla's draft.
 */
public final class MenuChatFeature {

    private MenuChatFeature() {
    }

    private static MenuChatScreen chat;
    /** The menu the chat lies over. */
    private static Screen host;
    /**
     * The chat key also types its letter: the window delivers the character right after the press that
     * opened the chat. One character is dropped, and only before the next frame, which that one
     * always arrives before - a chat key that types nothing must not cost the first real letter.
     */
    private static boolean swallowCharacters;
    /** The mouse buttons whose press the chat took, so their drag and release stay the chat's. */
    private static int heldButtons;
    /** The screen the held buttons were pressed in. */
    private static Screen heldIn = null;

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            MenuChatScreen open = current();
            if (open != null) open.keepTextInput();
        });
    }

    public static boolean isEnabled() {
        return AlpakaConfig.instance.chatInMenusEnabled;
    }

    /** Whether the chat is open over a menu right now. */
    public static boolean isOpen() {
        return current() != null;
    }

    /** Whether the chat is open over this screen. */
    public static boolean isOpenOver(Screen screen) {
        return screen != null && current() != null && host == screen;
    }

    /**
     * Whether the chat was last seen open over this screen, without checking it is still there:
     * for {@link TextInputFocus}, which the check itself asks.
     */
    public static boolean isTypingOver(Screen screen) {
        return screen != null && chat != null && host == screen;
    }

    /** Whether a chat is up, the chat screen or this one: what vanilla means by a focused chat. */
    public static boolean isChatUp() {
        return Minecraft.getInstance().gui.screen() instanceof ChatScreen || isOpen();
    }

    /**
     * The open chat, after checking it still has a menu under it: it follows the game to the next
     * menu, and closes when there is none or the feature was switched off.
     */
    private static MenuChatScreen current() {
        if (chat == null) return null;
        Screen screen = Minecraft.getInstance().gui.screen();
        if (!isEnabled() || screen == null || Minecraft.getInstance().player == null) {
            close(false);
            return null;
        }
        if (screen != host) {
            if (!canHost(screen)) {
                close(false);
                return null;
            }
            host = screen;
            // Setting the new menu switched text input off.
            chat.keepTextInput();
        }
        if (chat.width != screen.width || chat.height != screen.height) {
            chat.resize(screen.width, screen.height);
        }
        return chat;
    }

    private static boolean canHost(Screen screen) {
        // A letter typed into a search box, an anvil or a sign stays there.
        return screen instanceof AbstractContainerScreen<?> && !TextInputFocus.isTyping(screen);
    }

    /**
     * A key the menu did not take. Opens the chat when it is the chat or command key; returns
     * whether it did.
     */
    public static boolean tryOpen(Screen screen, KeyEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!isEnabled() || chat != null || mc.player == null || !canHost(screen)) return false;
        ChatComponent.ChatMethod method;
        if (mc.options.keyChat.matches(event)) {
            method = ChatComponent.ChatMethod.MESSAGE;
        } else if (mc.options.keyCommand.matches(event)) {
            method = ChatComponent.ChatMethod.COMMAND;
        } else {
            return false;
        }
        chat = mc.gui.hud.getChat().createScreen(method, MenuChatScreen::new);
        host = screen;
        chat.init(screen.width, screen.height);
        swallowCharacters = true;
        heldButtons = 0;
        return true;
    }

    /**
     * A key press, repeat or release, ahead of everything else. Returns true when the chat took it,
     * which is every key but F1 to F24 while it is open.
     */
    public static boolean onKey(int action, KeyEvent event) {
        MenuChatScreen open = current();
        if (open == null) return false;
        int key = event.key();
        if (isFunctionKey(key)) return false;
        if (action == InputConstants.RELEASE) {
            open.keyReleased(event);
            return true;
        }
        // On a Mac with MacOS Input Fixes, Escape and Tab arrive twice and that mod cancels the
        // first; acting on both would close the chat and then the menu.
        if (MacOSInputFixesCompat.isDiscardedCopy(key)) return false;
        open.afterKeyboardAction();
        open.keyPressed(event);
        finishIfAsked(open);
        return true;
    }

    /** F1 to F24, which are scancodes in two runs since 26.3. */
    private static boolean isFunctionKey(int key) {
        return (key >= InputConstants.KEY_F1 && key <= InputConstants.KEY_F12)
                || (key >= InputConstants.KEY_F13 && key <= InputConstants.KEY_F24);
    }

    /** A typed character. True when the chat took it. */
    public static boolean onCharacter(CharacterEvent event) {
        MenuChatScreen open = current();
        if (open == null) return false;
        if (swallowCharacters) {
            swallowCharacters = false;
        } else {
            open.charTyped(event);
        }
        return true;
    }

    /**
     * A mouse button pressed over the menu. True when it landed on something of the chat's, or on
     * the chat's box with an item on the cursor and no slot under it: the menu would take that for
     * a click beside it and throw the item, which a click on the chat never means.
     */
    public static boolean onMouseClicked(Screen screen, MouseButtonEvent event, boolean doubleClick) {
        if (!isOpenOver(screen)) return false;
        MenuChatScreen open = chat;
        boolean taken = open.mouseClicked(event, doubleClick);
        finishIfAsked(open);
        taken = taken || screen instanceof AbstractContainerScreen<?> container
                && !container.getMenu().getCarried().isEmpty()
                && ((AbstractContainerScreenAccessor) container).alpaka$hoveredSlot() == null
                && overChatBox(event.x(), event.y(), screen.width, screen.height);
        if (taken) {
            if (heldIn != screen) heldButtons = 0;
            heldIn = screen;
            heldButtons |= buttonBit(event);
        }
        return taken;
    }

    private static int buttonBit(MouseButtonEvent event) {
        return 1 << Math.clamp(event.button(), 0, 30);
    }

    /** Whether a point is on the open chat: its input line, or the box its lines are drawn in. */
    private static boolean overChatBox(double x, double y, int screenWidth, int screenHeight) {
        if (y >= screenHeight - 14) return true;
        HudBounds box;
        if (ChatHudElement.INSTANCE.isFeatureEnabled()) {
            box = ChatHudElement.INSTANCE.visiblePlacement(screenWidth, screenHeight).getBox();
        } else {
            // Vanilla's place: the bottom-left corner 40 pixels above the screen's bottom.
            HudBounds moved = ChatHudElement.INSTANCE.bounds();
            int bottom = screenHeight - 40;
            box = new HudBounds(0, bottom - moved.getHeight(), moved.getWidth(), bottom);
        }
        return box.contains(x, y);
    }

    /**
     * A mouse button let go. The release of a press the chat took is the chat's too: the menu acts
     * on releases as well, and one with an item on the cursor beside it throws the item.
     */
    public static boolean onMouseReleased(Screen screen, MouseButtonEvent event) {
        int bit = buttonBit(event);
        // Only in the menu the press came in: a release that never arrived (the menu closed while
        // the button was down) must not take the first one in a later screen.
        boolean held = screen == heldIn && (heldButtons & bit) != 0;
        if (screen != heldIn) heldButtons = 0;
        heldButtons &= ~bit;
        // Nothing held keeps no screen, which would otherwise hold a closed menu in memory.
        if (heldButtons == 0) heldIn = null;
        // Still the chat's when the chat closed meanwhile: the press was never the menu's.
        if (isOpenOver(screen)) chat.mouseReleased(event);
        return held;
    }

    /** A drag, the chat's when the press that started it was. */
    public static boolean onMouseDragged(Screen screen, MouseButtonEvent event, double dx, double dy) {
        if (screen != heldIn || (heldButtons & buttonBit(event)) == 0 || !isOpenOver(screen)) return false;
        chat.mouseDragged(event, dx, dy);
        return true;
    }

    /** The wheel scrolls the chat - or its suggestions - while it is open. */
    public static boolean onScroll(double yOffset) {
        MenuChatScreen open = current();
        if (open == null) return false;
        Minecraft mc = Minecraft.getInstance();
        double x = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double y = mc.mouseHandler.getScaledYPos(mc.getWindow());
        if (yOffset != 0) open.mouseScrolled(x, y, 0, yOffset);
        return true;
    }

    /**
     * Draws the chat on top of the menu, from the Screen hook Chat Peek uses: after the menu's own
     * content, before its tooltips, in a stratum of its own above the menu's blur and dimming.
     */
    public static void render(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        swallowCharacters = false;
        if (!isOpenOver(screen)) return;
        graphics.nextStratum();
        chat.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private static void finishIfAsked(MenuChatScreen open) {
        if (open.isFinished() && open == chat) close(true);
    }

    /** Closes the chat: finished by Enter or Escape, or interrupted by the menu going away. */
    private static void close(boolean finished) {
        MenuChatScreen closing = chat;
        chat = null;
        host = null;
        swallowCharacters = false;
        if (closing == null) return;
        if (finished) {
            closing.closeFinished();
        } else {
            closing.closeInterrupted();
        }
    }
}

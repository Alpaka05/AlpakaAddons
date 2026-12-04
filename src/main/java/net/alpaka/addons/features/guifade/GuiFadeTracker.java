package net.alpaka.addons.features.guifade;

/**
 * Tracks when the current GUI "session" began, so the container background can fade in once when
 * a GUI is first opened rather than on every screen that follows it.
 */
public final class GuiFadeTracker {

    /**
     * How long after a GUI closes a newly opened one still counts as the same session.
     *
     * Navigating Hypixel Skyblock menus does not swap one screen for another: the server closes the
     * window and opens the replacement a tick or two later, so the client briefly has no screen at
     * all. Without this grace period every backpack page and every menu click would look like a
     * fresh open and replay the fade. The player's own close ends the session at once, see
     * {@link #onPlayerClosedContainer()}.
     */
    private static final long SWITCH_GRACE_MS = 400L;

    private static long guiOpenTime = 0L;
    private static long guiCloseTime = 0L;

    private GuiFadeTracker() {}

    /**
     * The game's screen changes, from {@link net.minecraft.client.gui.Gui#setScreen}. Only a change
     * from no screen to one opens a session, and only one from a screen to none closes it: the
     * player's own close clears the screen twice (closeContainer, then Screen.onClose), and the
     * second, empty one must not count as a close the server's next window could follow.
     *
     * @param playerInventory the new screen is the player's own inventory, which only the player
     *                        opens (the inventory key) and never comes as part of a menu switch:
     *                        it always fades in, even right after a menu the server closed
     */
    public static void onScreenChange(boolean hadScreen, boolean hasScreen, boolean playerInventory) {
        if (!hadScreen && hasScreen) {
            if (playerInventory) guiCloseTime = 0L;
            onGuiOpened();
        } else if (hadScreen && !hasScreen) {
            onGuiClosed();
        }
    }

    public static void onGuiOpened() {
        long now = System.currentTimeMillis();

        // Reopening within the grace window is a menu switch, not a new session: keep the original
        // start time so the backdrop stays at full opacity instead of fading in again.
        if (guiCloseTime != 0L && now - guiCloseTime <= SWITCH_GRACE_MS) {
            return;
        }
        guiOpenTime = now;
    }

    public static void onGuiClosed() {
        guiCloseTime = System.currentTimeMillis();
    }

    /**
     * The player closed a container themselves (Escape, the inventory key). Only the server's
     * close-and-reopen is a menu switch; after the player's own close the next container they open
     * is a fresh one and fades in again, however soon it follows.
     */
    public static void onPlayerClosedContainer() {
        guiCloseTime = 0L;
    }

    public static long getGuiOpenTime() {
        if (guiOpenTime == 0L) {
            guiOpenTime = System.currentTimeMillis();
        }
        return guiOpenTime;
    }
}

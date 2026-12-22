package net.alpaka.addons.client.gui;

import net.minecraft.client.gui.screens.Screen;

/**
 * A key on a mouse button that a menu never saw pressed: its release is kept from the menu too. A
 * release on its own puts a carried item down in the slot under the mouse, or throws it beside the
 * menu. One per feature; only the menu the press came in counts, so a release that never arrived
 * (the menu closed first) can't take a later menu's.
 */
public final class SwallowedRelease {
    private Screen in = null;
    private int button = -1;

    /** The press of {@code button} in {@code screen} was kept from the menu. */
    public void swallowed(Screen screen, int button) {
        in = screen;
        this.button = button;
    }

    /** Whether this release belongs to a kept press; if so it is kept from the menu as well. */
    public boolean takes(Screen screen, int button) {
        if (screen != in || button != this.button) return false;
        in = null;
        this.button = -1;
        return true;
    }

    /** The menu closed: a release still owed to it never comes. */
    public void removed(Screen screen) {
        if (screen == in) {
            in = null;
            button = -1;
        }
    }
}

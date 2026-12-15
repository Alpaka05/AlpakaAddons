package net.alpaka.addons.features.dungeon.terminal;

import net.alpaka.addons.config.AlpakaConfig;

/**
 * The custom terminal window's look, picked under Custom Terminal GUI. Only the drawing changes:
 * the grid, its hit-testing and every click are the same in all of them.
 */
public enum TerminalGuiStyle {
    /** Plain rounded cells on a solid panel in the player's colors, no items. */
    FLAT("Flat"),
    /** As Flat on a see-through panel that blurs the world behind it. */
    GLASS("Glass"),
    /** A chest-like grey window with sunken slots and the real items, the solution behind them. */
    MINECRAFT("Minecraft");

    /** The names in the setting's list, in order. */
    public static final String[] NAMES = names();

    private final String displayName;

    TerminalGuiStyle(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    /** The style for a stored index; anything out of range from a hand-edited config is Flat. */
    public static TerminalGuiStyle of(int index) {
        TerminalGuiStyle[] all = values();
        return index >= 0 && index < all.length ? all[index] : FLAT;
    }

    /** The style as it is set now. */
    public static TerminalGuiStyle current() {
        return of(AlpakaConfig.instance.terminalGuiStyle);
    }

    /** Whether the cells stand for the items, which are then only shown as a fallback. */
    public boolean drawsCells() {
        return this != MINECRAFT;
    }

    private static String[] names() {
        TerminalGuiStyle[] all = values();
        String[] names = new String[all.length];
        for (int i = 0; i < all.length; i++) names[i] = all[i].displayName;
        return names;
    }
}

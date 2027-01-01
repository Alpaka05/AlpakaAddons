package net.alpaka.addons.client.hud;

import net.alpaka.addons.client.gui.HudPanel;

/**
 * Where each HUD starts out, in one place: the config's initial values and the editor's Reset both
 * read these. Only a fresh config and Reset use them; a position the player has saved stays put.
 *
 * Every default is anchored to the top-left corner for now, so each offset is simply the position
 * in GUI pixels; once positions are stored as anchor plus offset, these become those offsets.
 *
 * The layout keeps the mod's own text HUDs short and at the top of the left edge, since the chat
 * fills the left edge from the bottom up (its lowest line ends 40 pixels above the screen's bottom,
 * and ten lines reach 90 pixels above that):
 *
 * <ul>
 *   <li>A top row: the Performance HUD's one line, with the day first, in the corner.</li>
 *   <li>The boss timer centered along the top, under the HUD editor's bar; see
 *       {@link #CENTERED_X}.</li>
 *   <li>Under that row, the slayer session HUD, which at its tallest - ten rows - still ends above
 *       a full ten-line chat on a screen 270 GUI pixels tall (1080p at GUI scale 4).</li>
 *   <li>The player model right of the session HUD's rows, and low enough that the HUD editor's
 *       header and status line, centred along the top, never cover it.</li>
 * </ul>
 *
 * The panels keep a few pixels between them, so none of these HUDs overlap or touch. The boss
 * timer used to sit under the session HUD, where a session with every row on reached into it.
 */
public final class HudDefaults {
    private HudDefaults() {}

    /** The gap kept between two HUDs' panels, in GUI pixels. */
    private static final int PANEL_GAP = 7;
    /** One line of text: the font's line height. */
    private static final int LINE = 9;

    /** The top row's line. */
    private static final int TOP_ROW_Y = 10;

    /** The top-left corner. */
    public static final int PERFORMANCE_X = 10;
    public static final int PERFORMANCE_Y = TOP_ROW_Y;

    /**
     * An x that stands for "centered on the screen" rather than a pixel. Positions are absolute, so a
     * center depends on the screen's width; the HUD works it out each frame while its x is this.
     * Dragging it in the editor stores a real x again.
     */
    public static final int CENTERED_X = Integer.MIN_VALUE;

    /**
     * Centered along the top, where a running boss is easy to keep an eye on; shown only while a boss
     * is up. Its panel starts just below the HUD editor's bar and status line (to 59), which sit
     * centered at the top too and would otherwise cover it in the editor.
     */
    public static final int SLAYER_TIMER_X = CENTERED_X;
    public static final int SLAYER_TIMER_Y = 60 + HudPanel.PAD_Y;

    public static final int SLAYER_SESSION_X = 10;
    /** Under the top row: that row's panel bottom, the gap, then this panel's top padding. */
    public static final int SLAYER_SESSION_Y = TOP_ROW_Y + LINE + HudPanel.PAD_Y + PANEL_GAP + HudPanel.PAD_Y;

    /** Below the session HUD's tallest layout, on the left where the item lines have room to grow. */
    public static final int PROFIT_TRACKER_X = SLAYER_SESSION_X;
    public static final int PROFIT_TRACKER_Y = 150;

    /**
     * The avatar's feet; at the default size it stands 72 pixels tall and 48 wide. Right of the
     * session HUD's widest rows, and with its top at 60, below the HUD editor's header (to 59).
     */
    public static final int PLAYER_MODEL_X = 160;
    public static final int PLAYER_MODEL_Y = 132;

    /**
     * Only used once the inventory HUD is detached from the hotbar. It then starts over the top
     * row; it is the one HUD without a place of its own, since it is rarely detached.
     */
    public static final int INVENTORY_X = 10;
    public static final int INVENTORY_Y = 10;

    /**
     * Left of the crosshair, {@link #MINING_COMBO_GAP} from the middle of the screen whatever its
     * width: close enough to feel a combo without looking for it, and clear of the block being mined,
     * over which the coins and their value come up.
     */
    public static final int MINING_COMBO_X = CENTERED_X;
    public static final int MINING_COMBO_GAP = 48;
    public static final int MINING_COMBO_Y = 60;

    /**
     * Only used once the RPG HUD's bars are dragged off their place above the hotbar; they then
     * start under the top row's center.
     */
    public static final int RPG_HUD_X = 150;
    public static final int RPG_HUD_Y = 80;

    /** Below the performance line; the map is only shown in Catacombs runs. */
    public static final int DUNGEON_MAP_X = 10;
    public static final int DUNGEON_MAP_Y = 48;

    /**
     * An x that stands for "against the right edge", {@link #RIGHT_EDGE_MARGIN} from it, worked out
     * each frame like {@link #CENTERED_X}. Dragging it in the editor stores a real x again.
     */
    public static final int RIGHT_EDGE_X = Integer.MIN_VALUE + 1;
    public static final int RIGHT_EDGE_MARGIN = 10;

    /** The top-right corner, where a minimap is looked for and none of the mod's other HUDs sit. */
    public static final int ISLAND_MINIMAP_X = RIGHT_EDGE_X;
    public static final int ISLAND_MINIMAP_Y = 10;

    /**
     * An x that stands for "against the right edge", as {@link #CENTERED_X} stands for the center:
     * the HUD works out each frame the x that keeps it as far from the right edge as the left HUDs
     * keep from the left. Dragging it in the editor stores a real x again.
     */
    public static final int RIGHT_X = Integer.MIN_VALUE + 1;

    /** A y that stands for "against the bottom edge", the way {@link #RIGHT_X} works for x. */
    public static final int BOTTOM_Y = Integer.MIN_VALUE + 2;

    /**
     * The bottom-right corner, right of the hotbar. The left edge already holds the session HUD, the
     * dungeon map and the chat, which are all up in a fight too, and the right edge's middle and top
     * belong to Hypixel's sidebar, which reaches near the top at larger GUI scales. Notifications
     * slide in here too, but only for a few seconds. Shown only during a fight and for its summary.
     */
    public static final int DPS_METER_X = RIGHT_X;
    public static final int DPS_METER_Y = BOTTOM_Y;
}

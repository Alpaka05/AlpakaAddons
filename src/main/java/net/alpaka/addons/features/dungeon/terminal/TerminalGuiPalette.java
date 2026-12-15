package net.alpaka.addons.features.dungeon.terminal;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.colorblind.ColorblindMode;

import java.util.List;

/**
 * The custom terminal window's colors: the terminal colors from the settings, the window's own
 * background, cell and text colors, and which of them a cell gets. Pure apart from
 * {@link #current()}, so tests build one by hand.
 *
 * Every color here is steady: a cell's color follows from what the solution says about its slot,
 * never from the moment. In particular Click the Button on Time's button keeps its color whether or
 * not the moving pane is lined up with the target, so nothing turns into a "click now" cue
 * (design.md 1.8, critic.md C4).
 *
 * @param solution   what to click (Click in Order: the next one; Click the Button on Time: the button)
 * @param next       Click in Order: the one after
 * @param third      Click in Order: the third
 * @param rubixLeft  Change All to Same Color: panes that want left clicks
 * @param rubixRight Change All to Same Color: panes that want right clicks
 * @param melody     Click the Button on Time: the target column and the moving pane
 * @param background the window's background
 * @param cell       a cell the solution gives no color: done, not part of it, or not known yet
 * @param text       the title and the numbers on such cells
 * @param roundness  how round the corners are, 0 (square) to 100 (a cell becomes a circle)
 */
public record TerminalGuiPalette(int solution, int next, int third, int rubixLeft, int rubixRight, int melody,
                                 int background, int cell, int text, int roundness) {

    /** Text on a dark color, and on a light one. */
    public static final int TEXT_ON_DARK = 0xFFFFFFFF;
    public static final int TEXT_ON_LIGHT = 0xFF161616;
    public static final int MAX_ROUNDNESS = 100;

    public TerminalGuiPalette {
        roundness = Math.max(0, Math.min(MAX_ROUNDNESS, roundness));
    }

    /** The colors as they are set now. */
    public static TerminalGuiPalette current() {
        AlpakaConfig c = AlpakaConfig.instance;
        return new TerminalGuiPalette(ColorblindMode.setting(k -> k.terminalSolutionColor),
                ColorblindMode.setting(k -> k.terminalNextColor), ColorblindMode.setting(k -> k.terminalThirdColor),
                ColorblindMode.setting(k -> k.terminalRubixLeftColor), ColorblindMode.setting(k -> k.terminalRubixRightColor),
                ColorblindMode.setting(k -> k.terminalMelodyColor), c.terminalGuiBackgroundColor,
                c.terminalGuiCellColor, c.terminalGuiTextColor, c.terminalGuiRoundness);
    }

    /**
     * The color the solution gives a slot's cell, or 0 for none (done, not part of it, unknown).
     * Click the Button on Time: the target column's two panes (rows 0 and 4) and the moving pane in
     * the Melody color, the active row's button in the Solution color. Change All to Same Color:
     * the click direction's color. The others by their mark.
     */
    public int fill(TerminalSolution s, int slot) {
        TerminalKind kind = s.kind();
        if (kind.isMelody()) {
            int target = s.columnTarget();
            if (target >= 0 && (slot == target || slot == 4 * 9 + target)) return melody;
            if (s.activeRow() >= 0 && s.movingColumn() >= 0 && slot == s.activeRow() * 9 + s.movingColumn()) return melody;
            if (s.buttonSlot() >= 0 && slot == s.buttonSlot()) return solution;
        }
        if (kind == TerminalKind.RUBIX) {
            int clicks = s.clicks(slot);
            if (clicks != 0) return clicks > 0 ? rubixLeft : rubixRight;
        }
        return switch (s.mark(slot)) {
            case CLICK -> solution;
            case SECOND -> next;
            case THIRD -> third;
            default -> 0;
        };
    }

    /**
     * The Minecraft style's colors, all fixed whatever the settings say: the chest's greys, and for
     * the solution Minecraft's own dye colors, which {@link #paneColor} turns into the vanilla
     * stained glass pane of that color. Lime to click, light blue and purple for Click in Order's
     * second and third, lime and orange for left and right clicks, magenta for Click the Button on
     * Time - the mod's default colors as close as the dyes come.
     */
    public static TerminalGuiPalette minecraft() {
        return new TerminalGuiPalette(DYE_LIME, DYE_LIGHT_BLUE, DYE_PURPLE, DYE_LIME, DYE_ORANGE, DYE_MAGENTA,
                MC_PANEL, MC_SLOT, MC_TEXT, 0);
    }

    /** Minecraft's dye colors (DyeColor's texture colors) the Minecraft style draws the solution in. */
    public static final int DYE_LIME = 0xFF80C71F;
    public static final int DYE_LIGHT_BLUE = 0xFF3AB3DA;
    public static final int DYE_PURPLE = 0xFF8932B8;
    public static final int DYE_ORANGE = 0xFFF9801D;
    public static final int DYE_MAGENTA = 0xFFC74EBD;

    /** The dye name ("lime") of one of the Minecraft style's colors, for its stained glass pane; null for any other. */
    public static String paneColor(int argb) {
        return switch (argb) {
            case DYE_LIME -> "lime";
            case DYE_LIGHT_BLUE -> "light_blue";
            case DYE_PURPLE -> "purple";
            case DYE_ORANGE -> "orange";
            case DYE_MAGENTA -> "magenta";
            default -> null;
        };
    }

    /** Vanilla's window grey, slot grey, and the dark grey of a container's title. */
    public static final int MC_PANEL = 0xFFC6C6C6;
    public static final int MC_SLOT = 0xFF8B8B8B;
    public static final int MC_TEXT = 0xFF404040;

    /**
     * Whether text needs to be light on this color. A see-through color lets the dimmed game and
     * the window behind it show through, taken to be fairly dark, so it counts for the rest.
     */
    public static boolean dark(int argb) {
        float a = (argb >>> 24) / 255.0f;
        float r = ((argb >> 16) & 0xFF) / 255.0f;
        float g = ((argb >> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;
        float seen = a * (0.2126f * r + 0.7152f * g + 0.0722f * b) + (1.0f - a) * 0.2f;
        return seen < 0.6f;
    }

    /** Whether text in this color is light, by its color alone: light text gets a shadow, dark text none. */
    public static boolean light(int argb) {
        float r = ((argb >> 16) & 0xFF) / 255.0f;
        float g = ((argb >> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;
        return 0.2126f * r + 0.7152f * g + 0.0722f * b >= 0.6f;
    }

    /**
     * Whether the solution marks nothing in a full terminal that is not solved: a title or item the
     * solver cannot read, or practice of a terminal whose solver is off. The cells alone would then
     * leave the player stuck, so the window shows the items.
     */
    public boolean marksNothing(TerminalSolution s, List<TerminalItem> items) {
        if (s.solved()) return false;
        for (int slot : s.kind().playSlots()) {
            if (slot >= items.size() || items.get(slot).empty()) return false;
            if (fill(s, slot) != 0 || s.mark(slot) == TerminalSolution.Mark.DONE) return false;
        }
        return true;
    }

    /** The number on a cell filled with {@code fill}: light on a dark color, dark on a light one. */
    public static int labelOn(int fill) {
        return dark(fill) ? TEXT_ON_DARK : TEXT_ON_LIGHT;
    }

    /** Quieter text: the text color at about half its strength. */
    public int mutedText() {
        return scaleAlpha(text, 0.55f);
    }

    /** A neutral tint for outlines and marks: the text color, faint. */
    public int neutral(int alpha) {
        return withAlpha(text, alpha);
    }

    /** The corner radius of a cell {@code size} pixels wide. */
    public int cellRadius(int size) {
        return Math.round(size / 2.0f * roundness / MAX_ROUNDNESS);
    }

    /** The window's corner radius around cells of that radius, {@code pad} pixels in: square with square cells. */
    public int panelRadius(int cellRadius, int pad) {
        return roundness == 0 ? 0 : Math.min(10, Math.max(3, cellRadius + pad / 2));
    }

    public static int withAlpha(int argb, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (argb & 0x00FFFFFF);
    }

    /** The color with its alpha scaled by {@code factor} (0..1). */
    public static int scaleAlpha(int argb, float factor) {
        float f = Math.max(0.0f, Math.min(1.0f, factor));
        return withAlpha(argb, Math.round((argb >>> 24) * f));
    }
}

package net.alpaka.addons.features.colorblind;

import net.alpaka.addons.config.AlpakaConfig;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * Colorblind Mode: the one place the mod's signal colors pass through on their way to the screen,
 * so that right and wrong, next, locked and open, the dungeon map's rooms and the class colors stay
 * apart for a player who cannot tell red from green (or blue from yellow). See {@link CvdPalette}
 * for where the colors go and why.
 *
 * Only colors that mean something go through here. Colors the player picked stay theirs (unless
 * Also Adjust My Colors is on), and so do the menus' glass, the inventory gradient and the HUD texts'
 * Hypixel colors.
 */
public final class ColorblindMode {

    private ColorblindMode() {}

    /** The kinds of color vision the mode recolors for, in the order the setting lists them. */
    public enum Vision {
        OFF("Off"),
        DEUTERANOPIA("Deuteranopia"),
        PROTANOPIA("Protanopia"),
        TRITANOPIA("Tritanopia");

        public final String label;

        Vision(String label) {
            this.label = label;
        }

        /** Every kind, in order; {@code values()} would copy the array on every call, every frame. */
        static final Vision[] ALL = values();

        /** The kind stored at {@code index} in the config; off for an index no kind has. */
        public static Vision of(int index) {
            return index >= 0 && index < ALL.length ? ALL[index] : OFF;
        }
    }

    /** The setting's choices, by config value. */
    public static final String[] NAMES = {"Off", "Deuteranopia", "Protanopia", "Tritanopia"};

    /** The kind chosen in the settings. */
    public static Vision vision() {
        return Vision.of(AlpakaConfig.instance.colorblindMode);
    }

    /**
     * One of the mod's own signal colors (ARGB), as the chosen kind of color vision needs it. The
     * alpha stays; with the mode off the color comes back unchanged.
     */
    public static int signal(int argb) {
        return signal(argb, vision());
    }

    /** {@code argb} recolored for {@code vision}, its alpha kept. */
    public static int signal(int argb, Vision vision) {
        if (vision == Vision.OFF) return argb;
        return (argb & 0xFF000000) | mapped(argb & 0xFFFFFF, vision);
    }

    /**
     * A signal color the player can set, read from the config with {@code field} (a field such as
     * {@code c -> c.dungeonSolverColor}). While it still holds its default it is the mod's color and
     * is recolored like any other; once the player picked their own, it stays theirs, unless Also
     * Adjust My Colors is on.
     */
    public static int setting(ToIntFunction<AlpakaConfig> field) {
        AlpakaConfig config = AlpakaConfig.instance;
        return setting(field.applyAsInt(config), field.applyAsInt(defaults()), config.colorblindAdjustOwnColors, vision());
    }

    /** Pure core of {@link #setting(ToIntFunction)}. */
    static int setting(int value, int defaultValue, boolean adjustOwnColors, Vision vision) {
        return value == defaultValue || adjustOwnColors ? signal(value, vision) : value;
    }

    /** {@link #setting(ToIntFunction)} for a kind other than the chosen one, for the preview. */
    static int setting(ToIntFunction<AlpakaConfig> field, Vision vision) {
        return setting(field.applyAsInt(AlpakaConfig.instance), field.applyAsInt(defaults()),
                AlpakaConfig.instance.colorblindAdjustOwnColors, vision);
    }

    /**
     * A whole palette of signal colors, recolored. The same array comes back for the same array and
     * kind, so a caller that redraws only when its palette changes can compare by identity; with
     * the mode off that is {@code colors} itself. {@code colors} must not change afterwards.
     */
    public static int[] palette(int[] colors) {
        Vision vision = vision();
        if (vision == Vision.OFF) return colors;
        int[][] byVision = PALETTES.computeIfAbsent(colors, k -> new int[Vision.ALL.length][]);
        int[] recolored = byVision[vision.ordinal()];
        if (recolored == null) {
            recolored = new int[colors.length];
            for (int i = 0; i < colors.length; i++) recolored[i] = signal(colors[i], vision);
            byVision[vision.ordinal()] = recolored;
        }
        return recolored;
    }

    /**
     * Whether a ✔ and a ✖ go over things only a color tells apart as right and wrong, which Colorblind
     * Mode adds while it is on and its Check and Cross Marks are.
     */
    public static boolean marks() {
        return vision() != Vision.OFF && AlpakaConfig.instance.colorblindMarks;
    }

    private static final Map<int[], int[][]> PALETTES = Collections.synchronizedMap(new IdentityHashMap<>());

    /** A config as freshly created, for reading defaults from; made once, never saved. */
    private static AlpakaConfig defaults;

    private static AlpakaConfig defaults() {
        if (defaults == null) defaults = new AlpakaConfig();
        return defaults;
    }

    /**
     * Recolored colors, kept: the signal colors are asked for every frame, often many times, and
     * {@link CvdPalette#map} searches the gamut. Direct-mapped, one entry per slot, each packing the
     * kind and color it was made for with the result into one long, so a slot is read and written
     * whole and a stale or foreign one is told by its key.
     */
    private static final long[] CACHE = new long[512];

    private static int mapped(int rgb, Vision vision) {
        long key = ((long) vision.ordinal() << 24 | rgb) + (1L << 26);
        int slot = (int) (((rgb * 0x9E3779B1L) >>> 16) + vision.ordinal()) & (CACHE.length - 1);
        long entry = CACHE[slot];
        if (entry >>> 32 == key) return (int) entry & 0xFFFFFF;
        int result = CvdPalette.map(rgb, vision.ordinal());
        CACHE[slot] = key << 32 | (result & 0xFFFFFFFFL);
        return result;
    }
}

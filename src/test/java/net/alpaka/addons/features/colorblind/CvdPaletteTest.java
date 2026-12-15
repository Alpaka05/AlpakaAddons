package net.alpaka.addons.features.colorblind;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.colorblind.ColorblindMode.Vision;
import net.alpaka.addons.features.dungeonmap.DungeonMapColors;
import net.alpaka.addons.features.leapmenu.DungeonClass;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Colorblind Mode's palettes, checked the way they were made: every pair of signal colors the mod
 * shows together is run through Machado, Oliveira &amp; Fernandes' simulation of full dichromacy
 * (2009) and measured in OKLab, before and after the recoloring. The colors are the mod's own
 * defaults, read from where they are defined, so a changed default is checked again.
 */
class CvdPaletteTest {

    /** Machado et al. 2009, severity 1.0, on linear RGB. */
    private static final double[][] PROTAN = {
            {0.152286, 1.052583, -0.204868}, {0.114503, 0.786281, 0.099216}, {-0.003882, -0.048116, 1.051998}};
    private static final double[][] DEUTAN = {
            {0.367322, 0.860646, -0.227968}, {0.280085, 0.672501, 0.047413}, {-0.011820, 0.042940, 0.968881}};
    private static final double[][] TRITAN = {
            {1.255528, -0.076749, -0.178779}, {-0.078411, 0.930809, 0.147602}, {0.004733, 0.691367, 0.303900}};

    /** A pair that must read apart at a glance: right against wrong, this one against the next. */
    private static final double KEY_PAIR = 0.15;
    /** Any other pair shown together: this far apart, or three quarters of how far apart it is to normal vision. */
    private static final double OTHER_PAIR = 0.10;

    private static final AlpakaConfig DEFAULTS = new AlpakaConfig();

    private record Pair(String name, int a, int b, boolean key) {}

    /** Every pair of signal colors the mod shows together, with the mod's default colors. */
    private static List<Pair> pairs() {
        AlpakaConfig c = DEFAULTS;
        List<Pair> pairs = new ArrayList<>();
        group(pairs, "solver", true, Map.of("solution", c.dungeonSolverColor, "next", c.dungeonSolverNextColor,
                "wrong", c.dungeonSolverWrongColor));
        group(pairs, "terminal order", false, Map.of("solution", c.terminalSolutionColor, "second", c.terminalNextColor,
                "third", c.terminalThirdColor));
        pairs.add(new Pair("terminal order: solution-second", c.terminalSolutionColor, c.terminalNextColor, true));
        pairs.add(new Pair("rubix: left-right", c.terminalRubixLeftColor, c.terminalRubixRightColor, true));
        pairs.add(new Pair("melody: melody-solution", c.terminalMelodyColor, c.terminalSolutionColor, true));
        pairs.add(new Pair("doors: locked-openable", c.dungeonDoorLockedColor, c.dungeonDoorOpenableColor, true));
        pairs.add(new Pair("etherwarp: target-blocked", c.etherwarpOverlayColor, c.etherwarpOverlayFailColor, true));
        group(pairs, "route", true, Map.of("current", c.waypointsRouteCurrentColor, "next", c.waypointsRouteNextColor,
                "previous", c.waypointsRoutePreviousColor));
        pairs.add(new Pair("map checks: complete-failed", DungeonMapColors.COMPLETE, DungeonMapColors.FAILED, true));
        pairs.add(new Pair("map checks: cleared-complete", DungeonMapColors.CLEARED, DungeonMapColors.COMPLETE, false));
        pairs.add(new Pair("map checks: cleared-failed", DungeonMapColors.CLEARED, DungeonMapColors.FAILED, false));
        Map<String, Integer> rooms = new LinkedHashMap<>();
        rooms.put("room", DungeonMapColors.ROOM);
        rooms.put("entrance", DungeonMapColors.ENTRANCE);
        rooms.put("puzzle", DungeonMapColors.PUZZLE);
        rooms.put("trap", DungeonMapColors.TRAP);
        rooms.put("miniboss", DungeonMapColors.MINIBOSS);
        rooms.put("fairy", DungeonMapColors.FAIRY);
        rooms.put("blood", DungeonMapColors.BLOOD);
        group(pairs, "map rooms", false, rooms);
        Map<String, Integer> classes = new LinkedHashMap<>();
        assertEquals(Vision.OFF, ColorblindMode.vision(), "the class colors are read with the mode off");
        for (DungeonClass dungeonClass : DungeonClass.values()) classes.put(dungeonClass.getLabel(), dungeonClass.getColor());
        group(pairs, "classes", false, classes);
        // PriceGraph's rise and fall.
        pairs.add(new Pair("price: up-down", 0xFF5BE38A, 0xFFFF6B6B, true));
        return pairs;
    }

    private static void group(List<Pair> pairs, String name, boolean key, Map<String, Integer> colors) {
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(colors.entrySet());
        for (int i = 0; i < entries.size(); i++) {
            for (int j = i + 1; j < entries.size(); j++) {
                pairs.add(new Pair(name + ": " + entries.get(i).getKey() + "-" + entries.get(j).getKey(),
                        entries.get(i).getValue(), entries.get(j).getValue(), key));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = Vision.class, names = {"DEUTERANOPIA", "PROTANOPIA", "TRITANOPIA"})
    void everyPairShownTogetherStaysApart(Vision vision) {
        List<String> failures = new ArrayList<>();
        for (Pair pair : pairs()) {
            double after = seen(ColorblindMode.signal(pair.a, vision), ColorblindMode.signal(pair.b, vision), vision);
            double needed = pair.key ? KEY_PAIR : Math.min(OTHER_PAIR, 0.75 * distance(pair.a, pair.b));
            if (after < needed) {
                failures.add(String.format("%s: %.3f apart, needs %.3f (before %.3f)", pair.name, after, needed,
                        seen(pair.a, pair.b, vision)));
            }
        }
        assertEquals(List.of(), failures, vision + " leaves these pairs too alike");
    }

    @Test
    void theSimulationSeesTheProblemTheModeSolves() {
        // Solution green and Next yellow are one color to a deuteranope: the reason the mode exists.
        int solution = DEFAULTS.dungeonSolverColor;
        int next = DEFAULTS.dungeonSolverNextColor;
        assertTrue(seen(solution, next, Vision.DEUTERANOPIA) < 0.05, "the simulation should confuse green and yellow");
        assertTrue(seen(ColorblindMode.signal(solution, Vision.DEUTERANOPIA), ColorblindMode.signal(next, Vision.DEUTERANOPIA),
                Vision.DEUTERANOPIA) >= KEY_PAIR);
        // Red-green: green becomes a blue and red an orange-red, the established pairing.
        double[] green = lch(ColorblindMode.signal(0xFF55FF55, Vision.DEUTERANOPIA));
        double[] red = lch(ColorblindMode.signal(0xFFFF5555, Vision.DEUTERANOPIA));
        assertTrue(green[2] > 200 && green[2] < 270, "green should turn blue, hue " + green[2]);
        assertTrue(red[2] > 30 && red[2] < 60, "red should turn vermillion, hue " + red[2]);
    }

    @ParameterizedTest
    @EnumSource(Vision.class)
    void greysWhiteAndBlackStay(Vision vision) {
        for (int grey : new int[]{0x000000, 0xFFFFFF, 0x808080, 0x9E9E9E, 0x202020, 0x555D68, 0x9AA2B4, 0x000001}) {
            assertEquals(grey, CvdPalette.map(grey, vision.ordinal()), String.format("%06X under %s", grey, vision));
        }
    }

    @Test
    void offChangesNothing() {
        Random random = new Random(1);
        for (int i = 0; i < 2000; i++) {
            int argb = random.nextInt();
            assertEquals(argb, ColorblindMode.signal(argb, Vision.OFF));
        }
    }

    @ParameterizedTest
    @EnumSource(value = Vision.class, names = {"DEUTERANOPIA", "PROTANOPIA", "TRITANOPIA"})
    void theSameColorAlwaysGivesTheSameColor(Vision vision) {
        Random random = new Random(7);
        int[] colors = new int[3000];
        for (int i = 0; i < colors.length; i++) colors[i] = random.nextInt();
        // Twice through, so the second round reads the cache, which collides plenty at this size.
        for (int round = 0; round < 2; round++) {
            for (int argb : colors) {
                int expected = (argb & 0xFF000000) | CvdPalette.map(argb & 0xFFFFFF, vision.ordinal());
                assertEquals(expected, ColorblindMode.signal(argb, vision), String.format("%08X under %s", argb, vision));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = Vision.class, names = {"DEUTERANOPIA", "PROTANOPIA", "TRITANOPIA"})
    void alphaStaysAndTheResultIsAColor(Vision vision) {
        for (int alpha : new int[]{0x00, 0x50, 0xCC, 0xFF}) {
            int argb = alpha << 24 | 0xFF5555;
            assertEquals(alpha, ColorblindMode.signal(argb, vision) >>> 24);
        }
        Random random = new Random(3);
        for (int i = 0; i < 2000; i++) {
            int mapped = CvdPalette.map(random.nextInt(), vision.ordinal());
            assertEquals(mapped & 0xFFFFFF, mapped);
        }
    }

    @ParameterizedTest
    @EnumSource(value = Vision.class, names = {"DEUTERANOPIA", "PROTANOPIA", "TRITANOPIA"})
    void noColorLosesItsContrastOnDarkBackgrounds(Vision vision) {
        double floor = 3.0 * (0.05 + CvdPalette.luminance(0x101010)) - 0.05;
        Random random = new Random(11);
        for (int i = 0; i < 3000; i++) {
            int rgb = random.nextInt() & 0xFFFFFF;
            double before = CvdPalette.luminance(rgb);
            double after = CvdPalette.luminance(CvdPalette.map(rgb, vision.ordinal()));
            assertTrue(after >= Math.min(before, floor) - 0.004,
                    String.format("%06X under %s: luminance %.3f -> %.3f", rgb, vision, before, after));
        }
    }

    @ParameterizedTest
    @EnumSource(value = Vision.class, names = {"DEUTERANOPIA", "PROTANOPIA", "TRITANOPIA"})
    void aDarkerShadeStaysDarker(Vision vision) {
        // Berserk's red and the solver's, Tank's green and the solver's, two blues of the terminals.
        int[][] shades = {{0xD83A3A, 0xFF5555}, {0x2EB82E, 0x55FF55}, {0x5555FF, 0x3FA8FF}, {0xAA00AA, 0xFF55FF}};
        for (int[] pair : shades) {
            double dark = lch(CvdPalette.map(pair[0], vision.ordinal()))[0];
            double light = lch(CvdPalette.map(pair[1], vision.ordinal()))[0];
            assertTrue(dark < light, String.format("%06X should stay darker than %06X under %s", pair[0], pair[1], vision));
        }
    }

    @Test
    void thePlayersOwnColorsStayTheirs() {
        int solverDefault = DEFAULTS.dungeonSolverColor;
        int own = 0xCC00FF00;
        // Still the default: the mod's color, recolored.
        assertEquals(ColorblindMode.signal(solverDefault, Vision.DEUTERANOPIA),
                ColorblindMode.setting(solverDefault, solverDefault, false, Vision.DEUTERANOPIA));
        // Picked by the player: kept, unless Also Adjust My Colors is on.
        assertEquals(own, ColorblindMode.setting(own, solverDefault, false, Vision.DEUTERANOPIA));
        assertEquals(ColorblindMode.signal(own, Vision.DEUTERANOPIA),
                ColorblindMode.setting(own, solverDefault, true, Vision.DEUTERANOPIA));
        // And nothing at all with the mode off.
        assertEquals(own, ColorblindMode.setting(own, solverDefault, true, Vision.OFF));
    }

    @Test
    void anUnknownStoredKindIsOff() {
        assertEquals(Vision.OFF, Vision.of(-1));
        assertEquals(Vision.OFF, Vision.of(Vision.values().length));
        assertEquals(Vision.TRITANOPIA, Vision.of(3));
        assertEquals(Vision.values().length, ColorblindMode.NAMES.length);
        for (Vision vision : Vision.values()) assertEquals(vision.label, ColorblindMode.NAMES[vision.ordinal()]);
    }

    @Test
    void aPaletteKeepsItsIdentityPerKind() {
        // The Dungeon Map redraws its texture only when its palette is another array.
        int[] colors = {1, DungeonMapColors.BLOOD, DungeonMapColors.ENTRANCE};
        int stored = AlpakaConfig.instance.colorblindMode;
        try {
            AlpakaConfig.instance.colorblindMode = Vision.OFF.ordinal();
            assertTrue(ColorblindMode.palette(colors) == colors, "off: the palette itself");
            AlpakaConfig.instance.colorblindMode = Vision.DEUTERANOPIA.ordinal();
            int[] deutan = ColorblindMode.palette(colors);
            assertTrue(deutan != colors && ColorblindMode.palette(colors) == deutan, "one array per kind");
            for (int i = 0; i < colors.length; i++) assertEquals(ColorblindMode.signal(colors[i], Vision.DEUTERANOPIA), deutan[i]);
            assertEquals(1, deutan[0], "the map's marker slot stays as it is");
            AlpakaConfig.instance.colorblindMode = Vision.TRITANOPIA.ordinal();
            assertTrue(ColorblindMode.palette(colors) != deutan, "another kind, another array");
        } finally {
            AlpakaConfig.instance.colorblindMode = stored;
        }
    }

    // --- the simulation and OKLab distance ---

    /** How far apart two colors look to someone with {@code vision}, in OKLab. */
    private static double seen(int a, int b, Vision vision) {
        double[][] matrix = switch (vision) {
            case PROTANOPIA -> PROTAN;
            case DEUTERANOPIA -> DEUTAN;
            case TRITANOPIA -> TRITAN;
            case OFF -> null;
        };
        return distance(simulate(a, matrix), simulate(b, matrix));
    }

    private static double[] simulate(int rgb, double[][] m) {
        double r = CvdPalette.linear((rgb >> 16) & 0xFF);
        double g = CvdPalette.linear((rgb >> 8) & 0xFF);
        double b = CvdPalette.linear(rgb & 0xFF);
        if (m == null) return CvdPalette.oklabOfLinear(r, g, b);
        return CvdPalette.oklabOfLinear(clamp(m[0][0] * r + m[0][1] * g + m[0][2] * b),
                clamp(m[1][0] * r + m[1][1] * g + m[1][2] * b), clamp(m[2][0] * r + m[2][1] * g + m[2][2] * b));
    }

    /** How far apart two colors look with normal vision, in OKLab. */
    private static double distance(int a, int b) {
        return distance(CvdPalette.oklab(a & 0xFFFFFF), CvdPalette.oklab(b & 0xFFFFFF));
    }

    private static double distance(double[] p, double[] q) {
        return Math.sqrt((p[0] - q[0]) * (p[0] - q[0]) + (p[1] - q[1]) * (p[1] - q[1]) + (p[2] - q[2]) * (p[2] - q[2]));
    }

    /** OKLCh: lightness, chroma, hue in degrees. */
    private static double[] lch(int rgb) {
        double[] lab = CvdPalette.oklab(rgb & 0xFFFFFF);
        double hue = Math.toDegrees(Math.atan2(lab[2], lab[1]));
        return new double[]{lab[0], Math.hypot(lab[1], lab[2]), hue < 0 ? hue + 360 : hue};
    }

    private static double clamp(double x) {
        return Math.max(0.0, Math.min(1.0, x));
    }
}

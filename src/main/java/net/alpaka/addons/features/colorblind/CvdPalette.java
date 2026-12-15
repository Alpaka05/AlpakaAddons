package net.alpaka.addons.features.colorblind;

/**
 * Where Colorblind Mode takes a color, one palette per kind of color blindness. Pure and
 * deterministic: the same color and kind always give the same color, so the tests check every pair
 * without the game.
 *
 * Someone with deuteranopia or protanopia tells colors apart by lightness and along one axis only,
 * blue to yellow: red, orange, yellow and green all sit on its yellow side, which is why the
 * solvers' green, yellow and red look alike to them. Tritanopia keeps red to teal and loses blue to
 * yellow instead. So every color family is sent to a hue that stays apart on the axis that is left,
 * taken from Okabe and Ito's palette for color-blind readers (Okabe &amp; Ito 2008, made widely known
 * by Wong, Nature Methods 2011): for red-green blindness red goes to vermillion, green to sky blue,
 * purple to reddish purple. Tritanopia sees red and green well, so those stay; its blues, purples
 * and pinks are spread out towards violet, which it sees without color, away from orange. Where a
 * pair still meets, a little lightness or chroma keeps it apart. The tables were tuned against
 * Machado, Oliveira &amp; Fernandes' simulation of full dichromacy (2009) with distances in OKLab;
 * CvdPaletteTest checks the pairs the mod uses together.
 *
 * Colors keep their differences inside a family: a darker red stays darker than a light one, since
 * lightness and chroma shift with the color instead of snapping to one value, and a hue between two
 * families is blended between their targets. Greys, white and black look the same to everyone and
 * stay as they are; a nearly grey color moves only as far as it has color. No color comes out darker
 * than it went in where that would take it below 3:1 against a near-black background.
 */
final class CvdPalette {

    private CvdPalette() {}

    /**
     * The color families on the OKLCh hue circle, in degrees, as Minecraft's own colors sit: red,
     * orange (gold), yellow, green, cyan (aqua), blue, violet, magenta (light purple) and pink.
     */
    private static final double[] FAMILY_HUE = {25, 73, 109, 143, 195, 260, 295, 328, 352};

    /**
     * Per kind of color blindness, per family: the hue the family goes to, the lightness added to
     * it and the factor on its chroma. Yellow stays in every kind: it is the lightest color there
     * is and nobody confuses it with the colors it is used next to once those have moved.
     */
    private static final double[][][] TARGETS = {
            // Deuteranopia: vermillion, orange, yellow, light sky blue, pale cyan, deep blue,
            // reddish purple, pink-red and light pink.
            {{50, -0.06, 1.0}, {85, 0.04, 1.0}, {109, 0, 1}, {240, 0.05, 0.35}, {205, 0, 1.0},
                    {266, -0.06, 1.0}, {346, -0.06, 0.7}, {0, -0.02, 0.9}, {10, 0.05, 0.75}},
            // Protanopia: as deuteranopia, a little warmer, as protans see red darker.
            {{41, -0.06, 1.1}, {81, 0, 1.1}, {109, 0, 1}, {232, 0.04, 0.5}, {205, 0.04, 1.05},
                    {266, -0.06, 1.1}, {352, -0.06, 1.1}, {355, -0.06, 1.04}, {340, -0.03, 1.1}},
            // Tritanopia: red and orange stay, green and cyan turn bluish green, blue to violet
            // blue, and the purples and pinks towards violet.
            {{24, -0.06, 1.08}, {77, 0, 1.1}, {109, 0, 1}, {170, 0.05, 0.95}, {176, 0.06, 1.1},
                    {272, -0.02, 0.72}, {281, -0.06, 1.09}, {300, -0.05, 0.82}, {295, 0.01, 0.95}},
    };

    /** Below this OKLCh chroma a color counts as grey and stays; above {@link #FULL_CHROMA} it moves all the way. */
    private static final double NEUTRAL_CHROMA = 0.03;
    private static final double FULL_CHROMA = 0.08;
    private static final double MIN_LIGHTNESS = 0.30;
    private static final double MAX_LIGHTNESS = 0.97;
    /** How much lightness a color may give up to keep its chroma where its new hue has less room. */
    private static final double MAX_LIGHTNESS_DROP = 0.12;
    private static final int DROP_STEPS = 12;
    /** The luminance a color needs for 3:1 against #101010, the darkest background the mod draws on. */
    private static final double CONTRAST_FLOOR = 3.0 * (0.05 + luminance(0x101010)) - 0.05;

    /**
     * {@code rgb} (0xRRGGBB) recolored for {@code kind}: 1 deuteranopia, 2 protanopia, 3 tritanopia.
     * Any other kind gives the color back as it is. Slow-ish (it searches the gamut), so callers
     * cache; see {@link ColorblindMode}.
     */
    static int map(int rgb, int kind) {
        rgb &= 0xFFFFFF;
        if (kind < 1 || kind > TARGETS.length) return rgb;
        double[] lab = oklab(rgb);
        double chroma = Math.hypot(lab[1], lab[2]);
        if (chroma < NEUTRAL_CHROMA) return rgb;
        double hue = floorMod(Math.toDegrees(Math.atan2(lab[2], lab[1])), 360.0);

        // The two families the hue lies between, and how far along.
        double[][] targets = TARGETS[kind - 1];
        int n = FAMILY_HUE.length;
        int from = n - 1;
        double t = 0.0;
        for (int i = 0; i < n; i++) {
            double span = floorMod(FAMILY_HUE[(i + 1) % n] - FAMILY_HUE[i], 360.0);
            double offset = floorMod(hue - FAMILY_HUE[i], 360.0);
            if (offset <= span) {
                from = i;
                t = offset / span;
                break;
            }
        }
        double[] a = targets[from];
        double[] b = targets[(from + 1) % n];
        double newHue = angleLerp(a[0], b[0], t);
        double newLightness = clamp(lab[0] + a[1] + (b[1] - a[1]) * t, MIN_LIGHTNESS, MAX_LIGHTNESS);
        double newChroma = chroma * (a[2] + (b[2] - a[2]) * t);
        int out = fit(newLightness, newChroma, newHue);

        // Never darker than it was where that would cost it 3:1 on a dark background.
        double floor = Math.min(luminance(rgb), CONTRAST_FLOOR);
        for (int step = 1; luminance(out) < floor && step <= 40; step++) {
            out = fit(Math.min(0.99, newLightness + 0.01 * step), newChroma, newHue);
        }

        // A nearly grey color moves only as far as it has color.
        double weight = clamp((chroma - NEUTRAL_CHROMA) / (FULL_CHROMA - NEUTRAL_CHROMA), 0.0, 1.0);
        weight = weight * weight * (3.0 - 2.0 * weight);
        if (weight < 1.0) {
            double[] mapped = oklab(out);
            out = toRgb(lab[0] + (mapped[0] - lab[0]) * weight, lab[1] + (mapped[1] - lab[1]) * weight,
                    lab[2] + (mapped[2] - lab[2]) * weight);
        }
        return out;
    }

    /**
     * The color at that lightness, chroma and hue, keeping the hue: where sRGB cannot show the
     * chroma, the lightness comes down by up to {@link #MAX_LIGHTNESS_DROP} to make room (a light
     * blue cannot be very saturated, a slightly darker one can), and only then is the chroma cut.
     */
    private static int fit(double lightness, double chroma, double hue) {
        double bestLightness = lightness;
        double bestChroma = 0.0;
        for (int step = 0; step <= DROP_STEPS; step++) {
            double l = lightness - MAX_LIGHTNESS_DROP * step / DROP_STEPS;
            double room = maxChroma(l, hue);
            if (room >= chroma) return fromLch(l, chroma, hue);
            if (room > bestChroma) {
                bestLightness = l;
                bestChroma = room;
            }
        }
        return fromLch(bestLightness, bestChroma, hue);
    }

    /** The most chroma sRGB can show at that lightness and hue. */
    private static double maxChroma(double lightness, double hue) {
        double cos = Math.cos(Math.toRadians(hue));
        double sin = Math.sin(Math.toRadians(hue));
        double low = 0.0;
        double high = 0.4;
        for (int i = 0; i < 22; i++) {
            double mid = (low + high) / 2.0;
            if (inGamut(lightness, mid * cos, mid * sin)) low = mid;
            else high = mid;
        }
        return low;
    }

    private static int fromLch(double lightness, double chroma, double hue) {
        double h = Math.toRadians(hue);
        return toRgb(lightness, chroma * Math.cos(h), chroma * Math.sin(h));
    }

    // --- OKLab (Björn Ottosson, 2020) ---

    /** {@code rgb} in OKLab: lightness, a, b. */
    static double[] oklab(int rgb) {
        return oklabOfLinear(linear((rgb >> 16) & 0xFF), linear((rgb >> 8) & 0xFF), linear(rgb & 0xFF));
    }

    /** Linear sRGB in OKLab. */
    static double[] oklabOfLinear(double r, double g, double b) {
        double l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
        double m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
        double s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
        return new double[]{
                0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
                1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
                0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s};
    }

    /** OKLab in linear sRGB, unclamped. */
    private static double[] linearOfOklab(double lightness, double a, double b) {
        double l = cube(lightness + 0.3963377774 * a + 0.2158037573 * b);
        double m = cube(lightness - 0.1055613458 * a - 0.0638541728 * b);
        double s = cube(lightness - 0.0894841775 * a - 1.2914855480 * b);
        return new double[]{
                4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
                -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
                -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s};
    }

    private static boolean inGamut(double lightness, double a, double b) {
        double[] rgb = linearOfOklab(lightness, a, b);
        for (double c : rgb) {
            if (c < -1.0e-4 || c > 1.0 + 1.0e-4) return false;
        }
        return true;
    }

    private static int toRgb(double lightness, double a, double b) {
        double[] rgb = linearOfOklab(lightness, a, b);
        return (encode(rgb[0]) << 16) | (encode(rgb[1]) << 8) | encode(rgb[2]);
    }

    /** One sRGB channel (0..255) as linear light. */
    static double linear(int channel) {
        double c = channel / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static int encode(double linear) {
        double c = clamp(linear, 0.0, 1.0);
        double v = c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1.0 / 2.4) - 0.055;
        return (int) Math.round(v * 255.0);
    }

    /** Relative luminance as WCAG defines it, 0 (black) to 1 (white). */
    static double luminance(int rgb) {
        return 0.2126 * linear((rgb >> 16) & 0xFF) + 0.7152 * linear((rgb >> 8) & 0xFF) + 0.0722 * linear(rgb & 0xFF);
    }

    private static double cube(double x) {
        return x * x * x;
    }

    private static double clamp(double x, double low, double high) {
        return Math.max(low, Math.min(high, x));
    }

    private static double floorMod(double x, double m) {
        return x - m * Math.floor(x / m);
    }

    /** From hue {@code a} towards {@code b} by {@code t}, the short way round. */
    private static double angleLerp(double a, double b, double t) {
        double d = floorMod(b - a + 180.0, 360.0) - 180.0;
        return floorMod(a + d * t, 360.0);
    }
}

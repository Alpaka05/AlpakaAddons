package net.alpaka.addons.features.market;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Reading and writing coin amounts the way SkyBlock writes them. */
public final class Coins {
    private Coins() {}

    private static final DecimalFormatSymbols US = DecimalFormatSymbols.getInstance(Locale.US);

    /**
     * The few fixed formats, built once per thread: the market screens format many numbers every
     * frame, and a DecimalFormat is costly to build but not safe to share between threads.
     */
    private static final ThreadLocal<DecimalFormat> ONE_DECIMAL = format("0.#");
    private static final ThreadLocal<DecimalFormat> TWO_DECIMALS = format("0.##");
    private static final ThreadLocal<DecimalFormat> WHOLE = format("0");
    private static final ThreadLocal<DecimalFormat> GROUPED = format("#,##0.#");

    private static ThreadLocal<DecimalFormat> format(String pattern) {
        return ThreadLocal.withInitial(() -> new DecimalFormat(pattern, US));
    }
    /**
     * A comma with one or two digits after it and nothing more but a suffix: "1,5m", "2,25k". A
     * thousands separator always has three digits after it, so this can only be a decimal comma.
     */
    private static final java.util.regex.Pattern DECIMAL_COMMA = java.util.regex.Pattern.compile("(\\d+),(\\d{1,2})([kmb]?)");

    /**
     * A number as the player types it into one of Hypixel's inputs: digits with commas or a point,
     * optionally followed by k, m or b ("1.5m", "250k"). A comma before the last one or two digits
     * is a decimal point, as players from much of Europe write it ("1,5m"); one before three digits
     * separates thousands ("1,500,000"). Null for anything else.
     */
    public static Double parseInput(String text) {
        if (text == null) return null;
        String t = text.replace(" ", "").toLowerCase(Locale.ROOT);
        java.util.regex.Matcher decimal = DECIMAL_COMMA.matcher(t);
        t = decimal.matches() ? decimal.group(1) + "." + decimal.group(2) + decimal.group(3) : t.replace(",", "");
        if (t.isEmpty()) return null;
        double factor = 1;
        char last = t.charAt(t.length() - 1);
        if (last == 'k' || last == 'm' || last == 'b') {
            factor = last == 'k' ? 1e3 : last == 'm' ? 1e6 : 1e9;
            t = t.substring(0, t.length() - 1);
        }
        if (t.isEmpty() || !t.matches("\\d*\\.?\\d+|\\d+\\.")) return null;
        try {
            return Double.parseDouble(t) * factor;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * A number in plain digits, as it goes on one of Hypixel's signs: "4000000", "3.5". With
     * decimals, at most two; without, rounded to a whole number.
     */
    public static String plain(double value, boolean decimals) {
        if (!decimals) return Long.toString(Math.round(value));
        return java.math.BigDecimal.valueOf(Math.round(value * 100) / 100.0).stripTrailingZeros().toPlainString();
    }

    /** "950", "12.5k", "1.25M", "3.1B": short enough for a card. Below 1,000 one decimal at most. */
    public static String compact(double value) {
        double abs = Math.abs(value);
        // Each unit ends where rounding would write it as 1000 of itself: 999,700 is "1M", not "1000k".
        if (abs < 999.95) return trim(ONE_DECIMAL.get().format(value));
        if (abs < 999_500) return scaled(value / 1e3) + "k";
        if (abs < 999_500_000) return scaled(value / 1e6) + "M";
        return scaled(value / 1e9) + "B";
    }

    /** Three significant digits: 1.25, 12.5, 125. */
    private static String scaled(double value) {
        double abs = Math.abs(value);
        DecimalFormat format = (abs < 10 ? TWO_DECIMALS : abs < 100 ? ONE_DECIMAL : WHOLE).get();
        return trim(format.format(value));
    }

    private static String trim(String text) {
        return text.equals("-0") ? "0" : text;
    }

    /** The full amount with thousands separators and at most one decimal: "1,500,000". */
    public static String full(double value) {
        return GROUPED.get().format(value);
    }
}

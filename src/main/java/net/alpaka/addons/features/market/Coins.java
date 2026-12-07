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
    /** One part of a time; a number too long to be a time is skipped whole rather than overflowing parseLong. */
    private static final java.util.regex.Pattern TIME_PART = java.util.regex.Pattern.compile("(?<!\\d)(\\d{1,6})\\s*([dhms])");

    /**
     * A number as it appears in a lore line, such as "1,234,567.5". Null when it isn't one.
     */
    public static Double parseLore(String text) {
        if (text == null) return null;
        String cleaned = text.replace(",", "").trim();
        if (cleaned.isEmpty()) return null;
        try {
            return Double.parseDouble(cleaned);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * A number as the player types it into one of Hypixel's inputs: digits with commas or a point,
     * optionally followed by k, m or b ("1.5m", "250k"). A comma before the last one or two digits
     * is a decimal point, as players from much of Europe write it ("1,5m"); one before three digits
     * separates thousands ("1,500,000"). Null for anything else.
     */
    public static Double parseInput(String text) {
        if (text == null || text.isEmpty()) return null;
        int len = text.length();
        // Strip spaces and lowercase ASCII (plus Kelvin sign U+212A -> 'k' per Locale.ROOT) in one pass.
        char[] buf = new char[len];
        int n = 0;
        int commaCount = 0;
        int commaIdx = -1;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == ' ') continue;
            if (c >= 'A' && c <= 'Z') c = (char) (c + 32);
            else if (c == '\u212A') c = 'k';
            if (c == ',') {
                commaCount++;
                commaIdx = n;
            }
            buf[n++] = c;
        }
        if (n == 0) return null;

        // A comma with one or two digits after it and nothing more but a suffix ("1,5m", "2,25k"):
        // a thousands separator always has three digits after it, so this can only be a decimal comma.
        boolean decimalComma = false;
        if (commaCount == 1 && commaIdx > 0) {
            int endDigits = n;
            char tail = buf[n - 1];
            if (tail == 'k' || tail == 'm' || tail == 'b') endDigits = n - 1;
            int after = endDigits - commaIdx - 1;
            if (after == 1 || after == 2) {
                decimalComma = true;
                for (int i = 0; i < commaIdx; i++) {
                    if (buf[i] < '0' || buf[i] > '9') { decimalComma = false; break; }
                }
                if (decimalComma) {
                    for (int i = commaIdx + 1; i < endDigits; i++) {
                        if (buf[i] < '0' || buf[i] > '9') { decimalComma = false; break; }
                    }
                }
            }
        }
        if (decimalComma) {
            buf[commaIdx] = '.';
        } else if (commaCount > 0) {
            int write = 0;
            for (int i = 0; i < n; i++) {
                if (buf[i] != ',') buf[write++] = buf[i];
            }
            n = write;
            if (n == 0) return null;
        }

        double factor = 1;
        char last = buf[n - 1];
        if (last == 'k' || last == 'm' || last == 'b') {
            factor = last == 'k' ? 1e3 : last == 'm' ? 1e6 : 1e9;
            n--;
        }
        if (n == 0) return null;
        // Validate \d*\.?\d+|\d+\.
        int dots = 0;
        boolean anyDigit = false;
        for (int i = 0; i < n; i++) {
            char c = buf[i];
            if (c >= '0' && c <= '9') {
                anyDigit = true;
            } else if (c == '.') {
                if (++dots > 1) return null;
            } else {
                return null;
            }
        }
        if (!anyDigit) return null;
        try {
            return Double.parseDouble(new String(buf, 0, n)) * factor;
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

    /**
     * The seconds in a time Hypixel writes as "1d 5h", "5h 3m 12s" or "59s". -1 when nothing in it
     * reads as a time.
     */
    public static long seconds(String text) {
        if (text == null) return -1;
        java.util.regex.Matcher m = TIME_PART.matcher(text.toLowerCase(Locale.ROOT));
        long total = 0;
        boolean any = false;
        while (m.find()) {
            any = true;
            long n = Long.parseLong(m.group(1));
            total += switch (m.group(2)) {
                case "d" -> n * 86_400;
                case "h" -> n * 3_600;
                case "m" -> n * 60;
                default -> n;
            };
        }
        return any ? total : -1;
    }
}

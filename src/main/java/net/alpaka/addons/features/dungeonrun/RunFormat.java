package net.alpaka.addons.features.dungeonrun;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** How the timeline writes times: run times, differences, the axis and when a run was played. */
public final class RunFormat {

    /** Steps the time axis may be divided into, in milliseconds. */
    private static final long[] AXIS_STEPS = {
            5_000, 10_000, 15_000, 30_000, 60_000, 120_000, 300_000, 600_000, 900_000, 1_800_000, 3_600_000};

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US);

    private RunFormat() {}

    /** A time into the run as the end screen writes it, without its letters: "5:42", "1:03:07". */
    public static String clock(long ms) {
        long total = Math.max(0, ms) / 1_000L;
        long hours = total / 3_600L;
        long minutes = total / 60L % 60L;
        long seconds = total % 60L;
        if (hours > 0) return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        return String.format(Locale.ROOT, "%d:%02d", minutes, seconds);
    }

    /**
     * A difference between two times, signed, in tenths of a second under a minute: "-4.2", "+12.0",
     * "+1:03.4". Zero is "±0.0".
     */
    public static String delta(long ms) {
        long tenths = Math.round(Math.abs(ms) / 100.0);
        if (tenths == 0) return "±0.0";
        String sign = ms < 0 ? "-" : "+";
        long seconds = tenths / 10;
        long tenth = tenths % 10;
        if (seconds < 60) return String.format(Locale.ROOT, "%s%d.%d", sign, seconds, tenth);
        return String.format(Locale.ROOT, "%s%d:%02d.%d", sign, seconds / 60, seconds % 60, tenth);
    }

    /** {@link #delta} with its unit where it has none: "-4.2s", "+12.0s", "+1:03.4". */
    public static String deltaSeconds(long ms) {
        String delta = delta(ms);
        return delta.indexOf(':') >= 0 ? delta : delta + "s";
    }

    /** The same difference in words for a sentence: "12.3s faster", "1:03 slower". */
    public static String deltaWords(long ms) {
        long abs = Math.abs(ms);
        String amount = abs < 60_000
                ? String.format(Locale.ROOT, "%.1fs", abs / 1000.0)
                : clock(abs);
        if (Math.round(abs / 100.0) == 0) return "as fast as";
        return amount + (ms < 0 ? " faster than" : " slower than");
    }

    /**
     * The axis's step for a run of {@code durationMs} drawn {@code widthPx} wide: the smallest step
     * whose labels stay at least {@code minGapPx} apart.
     */
    public static long axisStep(long durationMs, int widthPx, int minGapPx) {
        if (durationMs <= 0 || widthPx <= 0) return AXIS_STEPS[0];
        double pxPerMs = widthPx / (double) durationMs;
        for (long step : AXIS_STEPS) {
            if (step * pxPerMs >= minGapPx) return step;
        }
        return AXIS_STEPS[AXIS_STEPS.length - 1];
    }

    /** When a run was played, short: "Today 21:14", "Yesterday 18:02", "Dec 12 20:11". */
    public static String played(long epochMs, long nowMs, ZoneId zone) {
        ZonedDateTime when = Instant.ofEpochMilli(epochMs).atZone(zone);
        LocalDate today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate();
        LocalDate day = when.toLocalDate();
        String time = TIME.format(when);
        if (day.equals(today)) return "Today " + time;
        if (day.equals(today.minusDays(1))) return "Yesterday " + time;
        return DAY.format(when) + " " + time;
    }
}

package net.alpaka.addons.features.dopamine;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * How cleanly the player mines: every block is timed from the moment they aim at it to the moment
 * it is gone, and compared with how fast that kind of block can go.
 *
 * <p>How fast it can go is learned from the player's own breaks rather than worked out from Mining
 * Speed: Hypixel breaks a block after a fixed time while it is held, so the quicker ones of the last
 * breaks are that time, with the player's ping and the server's lag already in it. It needs no tab
 * list widget and follows a new drill or a buff within a few blocks.
 *
 * <p>Pure; the caller passes the times in, all on one clock.
 */
final class MiningRhythm {

    enum Grade {
        /** Not enough breaks of this kind yet to compare with. */
        LEARNING,
        PERFECT, CLEAN, OK, SLOW
    }

    /** @param flick the player was on this block right after the one before broke */
    record Break(Grade grade, boolean flick) {}

    private record Entry(long at, long best, long spent) {}

    private static final int SAMPLES = 16;
    private static final int SAMPLES_NEEDED = 4;
    /** This share of the breaks is at least as quick as the time taken for the real one. */
    private static final double QUICK_SHARE = 0.3;

    /** Aim and breaks are seen in ticks, so anything within one of them is the same. */
    private static final long TICK_MS = 50;
    /** Getting to the next block within this long is a flick, and costs no efficiency. */
    static final long FLICK_MS = 150;
    /** A longer break between two blocks is a walk to the next vein, which is not timed. */
    static final long PAUSE_MS = 4_000;
    private static final long WINDOW_MS = 60_000;

    private final Map<String, ArrayDeque<Long>> samples = new HashMap<>();
    private final ArrayDeque<Entry> window = new ArrayDeque<>();
    private long lastBrokenAt = Long.MIN_VALUE;
    private long unitMs = 600;

    /**
     * @param kind what breaks at the same pace, a running ability included
     */
    Break broke(String kind, long startedAt, long brokenAt) {
        long spent = Math.max(1, brokenAt - startedAt);
        // Negative when the player was already on this block while the last one was still going.
        long gap = lastBrokenAt == Long.MIN_VALUE ? PAUSE_MS : startedAt - lastBrokenAt;
        boolean flick = gap <= FLICK_MS;
        lastBrokenAt = brokenAt;

        ArrayDeque<Long> times = samples.computeIfAbsent(kind, k -> new ArrayDeque<>());
        times.addLast(spent);
        if (times.size() > SAMPLES) times.removeFirst();
        if (times.size() < SAMPLES_NEEDED) return new Break(Grade.LEARNING, flick);

        long best = quick(times);
        unitMs = best + FLICK_MS;
        window.addLast(new Entry(brokenAt, best, spent + (gap >= PAUSE_MS ? 0 : Math.max(0, gap - FLICK_MS))));
        return new Break(grade(spent, best), flick);
    }

    private static Grade grade(long spent, long best) {
        if (spent <= best + TICK_MS) return Grade.PERFECT;
        if (spent <= best * 1.15 + TICK_MS) return Grade.CLEAN;
        if (spent <= best * 1.5 + TICK_MS) return Grade.OK;
        return Grade.SLOW;
    }

    private static long quick(ArrayDeque<Long> times) {
        long[] sorted = times.stream().mapToLong(Long::longValue).toArray();
        Arrays.sort(sorted);
        return sorted[(int) (sorted.length * QUICK_SHARE)];
    }

    /** How long one block takes at the current pace, the way to the next one included. */
    long unitMs() {
        return unitMs;
    }

    /** The last minute's best possible time as a share of the time it took, 0 to 100, or -1 before anything was timed. */
    int efficiency(long now) {
        while (!window.isEmpty() && now - window.peekFirst().at > WINDOW_MS) window.removeFirst();
        if (window.isEmpty()) return -1;
        long best = 0;
        long spent = 0;
        for (Entry e : window) {
            best += Math.min(e.best, e.spent);
            spent += e.spent;
        }
        return (int) Math.round(100.0 * best / spent);
    }

    /** A new combo starts with a clean minute; what was learned about the blocks stays. */
    void startOver() {
        window.clear();
        lastBrokenAt = Long.MIN_VALUE;
    }

    void reset() {
        startOver();
        samples.clear();
    }
}

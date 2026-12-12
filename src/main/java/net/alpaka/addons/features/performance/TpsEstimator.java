package net.alpaka.addons.features.performance;

/**
 * A server's ticks per second, from packets that arrive at a known number of ticks apart.
 *
 * Fed with how many ticks each packet stands for and when it arrived, it reports the ticks over
 * the real time they took across the last {@link #WINDOW_MS} ms - the average SkyHanni shows, over
 * about 100 ticks. One late or bunched packet moves that by a fraction, so the reading stays put
 * while the server runs steadily.
 *
 * When packets stop for longer than a stall (a second, or a few of the source's usual gaps when
 * those are longer), the silence is added to the time, so a frozen server reads as falling instead
 * of keeping its last value. Short gaps between packets never count against it.
 *
 * Pure arithmetic over timestamps passed in, so it can be tested without a game.
 */
public final class TpsEstimator {
    /** The span the rate is averaged over: about 100 ticks at full speed. */
    static final long WINDOW_MS = 5_000L;
    /** Packets kept; enough for one a tick over the whole window (power of 2 for bitmask indexing). */
    static final int CAPACITY = 128;
    private static final int MASK = CAPACITY - 1;
    /** Silence shorter than this is a normal gap, never a stall. */
    static final long MIN_STALL_MS = 1_000L;
    /** For slow sources, a stall is this many of their usual gaps. */
    static final int STALL_GAPS = 3;
    /** A gap this long is a pause or a reconnect; the window starts over after it. */
    static final long RESET_GAP_MS = 30_000L;
    static final float MAX_TPS = 20.0f;

    /**
     * Readings at or above this show as full speed. A healthy server measures 19.9 one second and
     * 20.0 the next; that tenth tells the player nothing and only makes the number flicker.
     */
    static final float FULL_SPEED_FROM = 19.5f;

    private final long[] times = new long[CAPACITY];
    private final long[] ticks = new long[CAPACITY];
    private int count = 0;
    private int head = 0;
    private long tickTotal = 0L;

    // Cached window summary so per-frame tps(nowMs) avoids walking up to 128 ring entries.
    private boolean windowCached = false;
    private long cachedNewestTime = 0L;
    private long cachedSpan = 0L;
    private long cachedTickSpan = 0L;
    private long cachedStall = 0L;
    private float cachedBaseRate = Float.NaN;

    /** A packet standing for {@code tickCount} ticks since the one before arrived at {@code nowMs}. */
    public synchronized void onTicks(long tickCount, long nowMs) {
        if (count > 0 && nowMs - times[newest()] > RESET_GAP_MS) reset();
        // The first packet only marks a start; the ticks it stands for ran before anything was timed.
        if (count > 0) tickTotal += tickCount;
        times[head] = nowMs;
        ticks[head] = tickTotal;
        head = (head + 1) & MASK;
        if (count < CAPACITY) count++;
        windowCached = false;
    }

    /** The tick rate at {@code nowMs}, or NaN until two packets have arrived. */
    public synchronized float tps(long nowMs) {
        if (count < 2) return Float.NaN;
        if (!windowCached) {
            int newest = newest();
            long newestTime = times[newest];
            // The oldest packet still inside the window, but at least the one before the newest.
            int oldest = (newest - 1) & MASK;
            int intervals = 1;
            for (int i = 2; i < count; i++) {
                int candidate = (newest - i) & MASK;
                if (newestTime - times[candidate] > WINDOW_MS) break;
                oldest = candidate;
                intervals = i;
            }
            long span = newestTime - times[oldest];
            long tickSpan = ticks[newest] - ticks[oldest];
            cachedNewestTime = newestTime;
            cachedSpan = span;
            cachedTickSpan = tickSpan;
            if (span <= 0) {
                cachedStall = Long.MAX_VALUE;
                cachedBaseRate = MAX_TPS;
            } else {
                cachedStall = Math.max(MIN_STALL_MS, STALL_GAPS * span / intervals);
                cachedBaseRate = Math.max(0.0f, Math.min(MAX_TPS, tickSpan * 1000.0f / span));
            }
            windowCached = true;
        }
        long silence = nowMs - cachedNewestTime;
        if (silence <= cachedStall) return cachedBaseRate;
        float rate = cachedTickSpan * 1000.0f / (cachedSpan + silence);
        return Math.max(0.0f, Math.min(MAX_TPS, rate));
    }

    /** A reading in tenths of a tick for the HUD, with near-full speed shown as 20.0; -1 for NaN. */
    public static int shownTenths(float tps) {
        if (Float.isNaN(tps)) return -1;
        if (tps >= FULL_SPEED_FROM) return Math.round(MAX_TPS * 10.0f);
        return Math.round(tps * 10.0f);
    }

    /** When the last packet arrived, or {@link Long#MIN_VALUE} before the first. */
    public synchronized long lastPacketMs() {
        return count == 0 ? Long.MIN_VALUE : times[newest()];
    }

    /** Packets counted since the last reset, up to {@link #CAPACITY}. */
    public synchronized int packets() {
        return count;
    }

    public synchronized void reset() {
        count = 0;
        head = 0;
        tickTotal = 0L;
        windowCached = false;
    }

    private int newest() {
        return (head - 1) & MASK;
    }
}

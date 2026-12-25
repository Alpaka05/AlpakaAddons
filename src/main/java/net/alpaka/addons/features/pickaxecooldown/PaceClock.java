package net.alpaka.addons.features.pickaxecooldown;

/**
 * Milliseconds that run with the server's ticks: 50 for every ping Hypixel sends per tick
 * (ServerTicks counts them), and smoothly in between so the ring does not move in steps. When the
 * server lags, the pings and this clock slow down together, as Hypixel's cooldowns do. Should the
 * pings stop (a server switch, a server that does not send them) it goes by the wall clock instead.
 *
 * <p>It never gets ahead of the wall by more than a tick: a server does not run faster than 20 ticks
 * a second, but more pings than that can arrive, and counting each of them made cooldowns end
 * seconds too early. Pings held up on the way and arriving together still count in full, for up to
 * {@link #MAX_CATCH_UP_MS}.
 *
 * <p>Never runs backwards, and only differences between readings mean anything. Pure; the caller
 * passes the counts in.
 */
final class PaceClock {

    static final long MS_PER_TICK = 50L;
    /** How far behind the wall the clock can be and still catch up with pings that arrive at once. */
    static final long MAX_CATCH_UP_MS = 2000L;

    private boolean started;
    private boolean wasLive;
    private long lastCount;
    private long lastMs;
    /** The clock at the last counted ping. */
    private long tickBase;
    /** Wall time that has passed and no ping has claimed yet. */
    private long unclaimedMs;
    private long value;

    /**
     * @param count      ServerTicks.count()
     * @param lastPingMs ServerTicks.lastPingMs(), on the same clock as nowMs
     * @param live       ServerTicks.live(nowMs)
     * @param nowMs      Util.getMillis()
     */
    long read(long count, long lastPingMs, boolean live, long nowMs) {
        if (!started) {
            started = true;
        } else if (live) {
            if (wasLive) {
                unclaimedMs = Math.min(MAX_CATCH_UP_MS, unclaimedMs + Math.max(0L, nowMs - lastMs));
                long step = Math.min(unclaimedMs, Math.max(0L, count - lastCount) * MS_PER_TICK);
                tickBase += step;
                unclaimedMs -= step;
            } else {
                tickBase = value;
                unclaimedMs = 0L;
            }
            long since = Math.min(MS_PER_TICK, Math.max(0L, nowMs - lastPingMs));
            value = Math.max(value, tickBase + since);
        } else {
            value += Math.max(0L, nowMs - lastMs);
        }
        wasLive = live;
        lastCount = count;
        lastMs = nowMs;
        return value;
    }
}

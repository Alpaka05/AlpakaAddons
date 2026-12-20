package net.alpaka.addons.features.pickaxecooldown;

/**
 * Milliseconds that run with the server's ticks: 50 for every ping Hypixel sends per tick
 * (ServerTicks counts them), and smoothly in between so the ring does not move in steps. When the
 * server lags, the pings and this clock slow down together, as Hypixel's cooldowns do. Should the
 * pings stop (a server switch, a server that does not send them) it goes by the wall clock instead.
 *
 * <p>Never runs backwards, and only differences between readings mean anything. Pure; the caller
 * passes the counts in.
 */
final class PaceClock {

    static final long MS_PER_TICK = 50L;

    private boolean started;
    private boolean wasLive;
    private long lastCount;
    private long lastMs;
    /** The clock at the last counted ping. */
    private long tickBase;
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
            if (wasLive) tickBase += Math.max(0L, count - lastCount) * MS_PER_TICK;
            else tickBase = value;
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

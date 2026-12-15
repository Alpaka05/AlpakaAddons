package net.alpaka.addons.features.deathrecap;

/**
 * The player's health, one sample per client tick, for the last few seconds.
 *
 * <p>A fixed ring of primitive arrays: adding a sample writes four slots and allocates nothing, so
 * the history can run every tick for as long as the feature is on. Only a death copies a stretch out
 * of it ({@link #window}).
 */
public final class HealthHistory {

    /** The sample's health came from the action bar, in SkyBlock's own numbers; otherwise vanilla's hearts. */
    public static final int SKYBLOCK = 1;

    private final long[] times;
    private final float[] health;
    private final float[] max;
    private final byte[] flags;
    private final byte[] tags;

    /** Where the next sample goes. */
    private int head;
    private int size;

    public HealthHistory(int capacity) {
        if (capacity < 2) throw new IllegalArgumentException("capacity " + capacity);
        times = new long[capacity];
        health = new float[capacity];
        max = new float[capacity];
        flags = new byte[capacity];
        tags = new byte[capacity];
    }

    /** Adds a sample, dropping the oldest once the ring is full. */
    public void add(long timeMs, float health, float max, int flags, HitTag tag) {
        times[head] = timeMs;
        this.health[head] = health;
        this.max[head] = max;
        this.flags[head] = (byte) flags;
        this.tags[head] = (byte) tag.ordinal();
        head = (head + 1) % times.length;
        if (size < times.length) size++;
    }

    public int size() {
        return size;
    }

    public int capacity() {
        return times.length;
    }

    public void clear() {
        head = 0;
        size = 0;
    }

    /** The time of the newest sample, or 0 with none. */
    public long newestTime() {
        return size == 0 ? 0L : times[(head - 1 + times.length) % times.length];
    }

    /** The samples taken from {@code fromMs} to {@code toMs}, both included, oldest first. */
    public Window window(long fromMs, long toMs) {
        int oldest = (head - size + times.length) % times.length;
        int first = -1;
        int count = 0;
        for (int i = 0; i < size; i++) {
            long t = times[(oldest + i) % times.length];
            if (t < fromMs || t > toMs) continue;
            if (first < 0) first = i;
            count = i - first + 1;
        }
        long[] t = new long[count];
        float[] h = new float[count];
        float[] m = new float[count];
        byte[] f = new byte[count];
        byte[] g = new byte[count];
        for (int i = 0; i < count; i++) {
            int at = (oldest + first + i) % times.length;
            t[i] = times[at];
            h[i] = health[at];
            m[i] = max[at];
            f[i] = flags[at];
            g[i] = tags[at];
        }
        return new Window(t, h, m, f, g);
    }

    /** A stretch of the history, copied out, oldest first. */
    public record Window(long[] times, float[] health, float[] max, byte[] flags, byte[] tags) {
        public int size() {
            return times.length;
        }

        public boolean skyblock(int i) {
            return (flags[i] & SKYBLOCK) != 0;
        }

        public HitTag tag(int i) {
            return HitTag.ofOrdinal(tags[i]);
        }
    }
}

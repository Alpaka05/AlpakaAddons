package net.alpaka.addons.features.dopamine;

import java.util.ArrayList;
import java.util.List;

/**
 * The combo: how many blocks in a row the player broke without a pause, the rank they hold with
 * their rhythm, and the feed of what just happened.
 *
 * <p>The count only ends by running out of time. The rank moves both ways: clean breaks, quick
 * switches, Spread and Pristine fill its meter, and it drains all the time, faster the higher it is.
 * The drain runs in blocks rather than seconds, so a slow drill can hold the top rank as well as a
 * fast one; at the top it takes nothing but perfect breaks.
 *
 * <p>Pure; the caller passes the times in and plays what the {@link Listener} hears.
 */
final class MiningCombo {

    interface Listener {
        /** A rank this combo had not reached before. */
        void rankUp(int rank);

        void milestone(int count);

        /** The first block past the best combo so far, once per combo. */
        void newBest(int count);
    }

    /** One line of the feed. The same thing again counts up instead of adding a line. */
    static final class FeedLine {
        final String text;
        final int color;
        final long bornAt;
        long at;
        int count = 1;

        private FeedLine(String text, int color, long now) {
            this.text = text;
            this.color = color;
            this.bornAt = now;
            this.at = now;
        }
    }

    static final String[] RANKS = {"D", "C", "B", "A", "S", "SS", "SSS"};
    /** Each rank by the thing it is worth, from the first block you dig to the best gemstone cut. */
    static final String[] RANK_WORDS = {"Dirt", "Copper", "Bronze", "Amber", "Sapphire", "Scatha", "Perfect"};
    static final int[] RANK_COLORS = {0xFFAAAAAA, 0xFF55FFFF, 0xFF55FF55, 0xFFFFFF55, 0xFFFFAA00, 0xFFFF5555, 0xFFFF55FF};

    static final int MILESTONE = 50;
    /** A best below this is beaten all the time in the first minutes, which is nothing to celebrate. */
    static final int BEST_WORTH_BEATING = 25;

    static final long FEED_MS = 2_500;
    static final int FEED_LINES = 5;
    /** How long an ended combo stays up, fading. */
    static final long ENDED_MS = 1_500;

    private static final int SPREAD_COLOR = 0xFF55FFFF;

    private final Listener listener;
    private final List<FeedLine> feed = new ArrayList<>();

    private int count;
    private long lastHitAt;
    private double meter;
    private int topRank;
    private int startBest;
    private boolean beatBest;

    private int endedCount;
    private long endedAt;
    private long lastDrainAt;

    MiningCombo(Listener listener) {
        this.listener = listener;
    }

    /** A block the player broke themselves. */
    void broke(MiningRhythm.Break timed, int best, long now) {
        double gain = switch (timed.grade()) {
            case PERFECT -> 0.30;
            case CLEAN -> 0.17;
            case OK -> 0.10;
            case LEARNING -> 0.15;
            case SLOW -> -0.20;
        };
        switch (timed.grade()) {
            case PERFECT -> feed("PERFECT", 0xFFFFFF55, now);
            case CLEAN -> feed("CLEAN", 0xFF55FF55, now);
            case SLOW -> feed("SLOW", 0xFFFF5555, now);
            default -> { }
        }
        if (timed.flick()) {
            gain += 0.07;
            feed("FLICK", 0xFFFFFFFF, now);
        }
        add(best, now);
        fill(gain);
    }

    /** A block that went with one of the player's own; {@code source} is what took it. */
    void spread(String source, int best, long now) {
        // Only the player's own blocks start a combo: what breaks by itself may be someone else's.
        if (count == 0) return;
        feed(source, SPREAD_COLOR, now);
        add(best, now);
        fill(0.05);
    }

    void pristine(int size, long now) {
        if (count == 0) return;
        feed(size > 1 ? "PRISTINE " + size + "x" : "PRISTINE", sizeColor(size), now);
        fill(0.12 * Math.min(size, 5));
    }

    void ability(String name, long now) {
        if (count == 0) return;
        feed(name.toUpperCase(java.util.Locale.ROOT), 0xFFFFAA00, now);
        fill(0.4);
        // Using it takes a moment away from the vein, which should not cost the combo.
        lastHitAt = now;
    }

    /** The player left a block they had started on. */
    void letGo(long now) {
        if (count == 0) return;
        feed("LET GO", 0xFFAAAAAA, now);
        fill(-0.15);
    }

    private void add(int best, long now) {
        if (count == 0) {
            startBest = best;
            beatBest = false;
            topRank = 0;
            meter = 0;
            lastDrainAt = now;
        }
        count++;
        lastHitAt = now;
        if (!beatBest && startBest >= BEST_WORTH_BEATING && count > startBest) {
            beatBest = true;
            feed("NEW BEST", 0xFFFFAA00, now);
            listener.newBest(count);
        } else if (count % MILESTONE == 0) {
            listener.milestone(count);
        }
    }

    private void fill(double amount) {
        if (count == 0) return;
        // Higher ranks fill slower; what costs meter costs the same everywhere.
        double scaled = amount > 0 ? amount / (1 + 0.15 * rank()) : amount;
        meter = Math.clamp(meter + scaled, 0, RANKS.length - 0.001);
        if (rank() > topRank) {
            topRank = rank();
            listener.rankUp(topRank);
        }
    }

    /**
     * @param unitMs    how long one block takes at the player's pace
     * @param timeoutMs how long a combo lasts without a block
     * @return the count of a combo that ended just now, else 0
     */
    int tick(long unitMs, long timeoutMs, long now) {
        feed.removeIf(line -> now - line.at > FEED_MS);
        if (count == 0) return 0;
        double units = Math.max(0, now - lastDrainAt) / (double) Math.max(100, unitMs);
        lastDrainAt = now;
        meter = Math.max(0, meter - units * (0.04 + 0.022 * rank()));
        if (now - lastHitAt <= timeoutMs) return 0;
        return end(now);
    }

    private int end(long now) {
        endedCount = count;
        endedAt = now;
        count = 0;
        return endedCount;
    }

    /** Ends it without a trace. */
    void clear() {
        count = 0;
        endedCount = 0;
        meter = 0;
        topRank = 0;
        feed.clear();
    }

    private void feed(String text, int color, long now) {
        for (FeedLine line : feed) {
            if (line.text.equals(text)) {
                line.count++;
                line.at = now;
                return;
            }
        }
        // The line that was quiet the longest makes room, so one still counting up stays where it is.
        if (feed.size() >= FEED_LINES) {
            FeedLine oldest = feed.getFirst();
            for (FeedLine line : feed) if (line.at < oldest.at) oldest = line;
            feed.remove(oldest);
        }
        feed.add(new FeedLine(text, color, now));
    }

    /** Gold, green, aqua, purple, pink: a normal proc up to one worth five. */
    static int sizeColor(int size) {
        return switch (Math.min(size, 5)) {
            case 1 -> 0xFFFFAA00;
            case 2 -> 0xFF55FF55;
            case 3 -> 0xFF55FFFF;
            case 4 -> 0xFFAA55FF;
            default -> 0xFFFF55FF;
        };
    }

    int count() {
        return count;
    }

    int rank() {
        return (int) meter;
    }

    /** How far the meter is to the next rank, 0 to 1. */
    float rankProgress() {
        return (float) (meter - rank());
    }

    /** What is left of the time for the next block, 1 to 0. */
    float timeLeft(long timeoutMs, long now) {
        return count == 0 ? 0 : Math.clamp(1 - (now - lastHitAt) / (float) timeoutMs, 0, 1);
    }

    long lastHitAt() {
        return lastHitAt;
    }

    boolean beatBest() {
        return beatBest;
    }

    /** The combo that just ended while it still fades, else 0. */
    int endedCount(long now) {
        return now - endedAt < ENDED_MS ? endedCount : 0;
    }

    float endedFade(long now) {
        return Math.clamp(1 - (now - endedAt) / (float) ENDED_MS, 0, 1);
    }

    List<FeedLine> feed() {
        return feed;
    }
}

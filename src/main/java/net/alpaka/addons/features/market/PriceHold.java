package net.alpaka.addons.features.market;

/**
 * Holds a suspicious price back until the player confirms it a second time, on purpose.
 *
 * The first confirm never goes through. The next one does only when it is a press of its own: not
 * the key still held down or repeating, and not the second half of a double press. Every try in
 * between starts the wait again, so hammering Enter does not get through either. Changing the text
 * starts over.
 */
final class PriceHold {
    /** The shortest time between two confirms for the second to count. A double press takes well under half a second. */
    static final long PAUSE_MS = 800L;
    /**
     * How long the player has to stop typing before the warning shows by itself: "1267000" passes
     * through six numbers that look like slips, and must not flash red on its way.
     */
    static final long TYPING_MS = 1000L;

    private String text = null;
    private long changedAt = 0L;
    private boolean held = false;
    private long triedAt = 0L;
    private boolean keyDown = false;

    /** Notes what the field holds now. Called as often as wanted; only a change does anything. */
    void typed(String now, long timeMs) {
        if (now.equals(text)) return;
        text = now;
        changedAt = timeMs;
        held = false;
    }

    /** The player confirms this suspicious price: whether it may go through. */
    boolean confirm(String now, boolean byKey, long timeMs) {
        typed(now, timeMs);
        boolean again = held && timeMs - triedAt >= PAUSE_MS && !(byKey && keyDown);
        held = true;
        triedAt = timeMs;
        keyDown = byKey;
        return again;
    }

    /** The confirming key was let go. */
    void keyReleased() {
        keyDown = false;
    }

    /** Whether this text was held back once already, and the next confirm may send it. */
    boolean held() {
        return held;
    }

    /** Whether the warning is to show: the price was held back, or the player stopped typing. */
    boolean shows(long timeMs) {
        return held || (text != null && timeMs - changedAt >= TYPING_MS);
    }
}

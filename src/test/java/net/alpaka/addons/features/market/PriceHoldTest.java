package net.alpaka.addons.features.market;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PriceHoldTest {
    private static final long T = 1_000_000L;

    @Test
    void theSecondDeliberateConfirmGoesThrough() {
        PriceHold hold = new PriceHold();
        assertFalse(hold.confirm("1.27", true, T));
        hold.keyReleased();
        assertTrue(hold.confirm("1.27", true, T + PriceHold.PAUSE_MS));
    }

    @Test
    void aDoublePressDoesNot() {
        PriceHold hold = new PriceHold();
        assertFalse(hold.confirm("1.27", true, T));
        hold.keyReleased();
        assertFalse(hold.confirm("1.27", true, T + 180));
        hold.keyReleased();
        // Hammering on starts the wait again each time.
        assertFalse(hold.confirm("1.27", true, T + 900));
        hold.keyReleased();
        assertTrue(hold.confirm("1.27", true, T + 1800));
    }

    @Test
    void aHeldKeyDoesNotHoweverSlowlyItRepeats() {
        PriceHold hold = new PriceHold();
        assertFalse(hold.confirm("1.27", true, T));
        for (int i = 1; i < 20; i++) assertFalse(hold.confirm("1.27", true, T + i * 1000L));
        hold.keyReleased();
        assertTrue(hold.confirm("1.27", true, T + 30_000L));
    }

    @Test
    void aDoubleClickDoesNot() {
        PriceHold hold = new PriceHold();
        assertFalse(hold.confirm("1.27", false, T));
        assertFalse(hold.confirm("1.27", false, T + 200));
        assertTrue(hold.confirm("1.27", false, T + 1500));
    }

    @Test
    void anotherPriceStartsOver() {
        PriceHold hold = new PriceHold();
        assertFalse(hold.confirm("1.27", false, T));
        assertFalse(hold.confirm("1.28", false, T + 2000));
        hold.typed("1.2", T + 3000);
        hold.typed("1.28", T + 3100);
        assertFalse(hold.confirm("1.28", false, T + 6000));
    }

    @Test
    void theWarningWaitsForTheTypingToStop() {
        PriceHold hold = new PriceHold();
        assertFalse(hold.shows(T));
        hold.typed("1", T);
        hold.typed("12", T + 900);
        assertFalse(hold.shows(T + 1500));
        assertTrue(hold.shows(T + 900 + PriceHold.TYPING_MS));
        hold.typed("126", T + 2500);
        assertFalse(hold.shows(T + 2600));
        hold.confirm("126", true, T + 2600);
        assertTrue(hold.shows(T + 2600));
    }
}

package net.alpaka.addons.features.guifade;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuiFadeTrackerTest {

    private static void pause() throws InterruptedException {
        Thread.sleep(20);
    }

    @Test
    void serverCloseAndReopenKeepsTheFadeFinished() throws InterruptedException {
        GuiFadeTracker.onPlayerClosedContainer();
        GuiFadeTracker.onGuiOpened();
        long start = GuiFadeTracker.getGuiOpenTime();
        pause();
        GuiFadeTracker.onGuiClosed();
        pause();
        GuiFadeTracker.onGuiOpened();
        assertEquals(start, GuiFadeTracker.getGuiOpenTime(), "a backpack page switch must not fade again");
    }

    @Test
    void playersOwnCloseFadesTheNextOpenAgain() throws InterruptedException {
        GuiFadeTracker.onPlayerClosedContainer();
        GuiFadeTracker.onGuiOpened();
        long start = GuiFadeTracker.getGuiOpenTime();
        pause();
        GuiFadeTracker.onGuiClosed();
        GuiFadeTracker.onPlayerClosedContainer();
        pause();
        GuiFadeTracker.onGuiOpened();
        assertTrue(GuiFadeTracker.getGuiOpenTime() > start, "reopening right after closing it yourself fades in");
    }
}

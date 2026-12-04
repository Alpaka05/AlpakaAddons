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

    /** The inventory key or Escape, as the game runs it: closeContainer, then Screen.onClose. */
    @Test
    void playersCloseAsTheGameRunsItFadesTheNextOpenAgain() throws InterruptedException {
        GuiFadeTracker.onPlayerClosedContainer();
        GuiFadeTracker.onScreenChange(false, true, false);
        long start = GuiFadeTracker.getGuiOpenTime();
        pause();
        GuiFadeTracker.onScreenChange(true, false, false);
        GuiFadeTracker.onPlayerClosedContainer();
        GuiFadeTracker.onScreenChange(false, false, false);
        pause();
        GuiFadeTracker.onScreenChange(false, true, false);
        assertTrue(GuiFadeTracker.getGuiOpenTime() > start, "spamming the inventory key fades in every time");
    }

    @Test
    void serverCloseAsTheGameRunsItKeepsTheFadeFinished() throws InterruptedException {
        GuiFadeTracker.onPlayerClosedContainer();
        GuiFadeTracker.onScreenChange(false, true, false);
        long start = GuiFadeTracker.getGuiOpenTime();
        pause();
        GuiFadeTracker.onScreenChange(true, false, false);
        pause();
        GuiFadeTracker.onScreenChange(false, true, false);
        assertEquals(start, GuiFadeTracker.getGuiOpenTime(), "a menu switch by the server must not fade again");
    }

    @Test
    void theInventoryAlwaysFadesInEvenRightAfterAServerClose() throws InterruptedException {
        GuiFadeTracker.onPlayerClosedContainer();
        GuiFadeTracker.onScreenChange(false, true, false);
        long start = GuiFadeTracker.getGuiOpenTime();
        pause();
        GuiFadeTracker.onScreenChange(true, false, false);
        pause();
        GuiFadeTracker.onScreenChange(false, true, true);
        assertTrue(GuiFadeTracker.getGuiOpenTime() > start, "the player's own inventory is never part of a menu switch");
    }
}

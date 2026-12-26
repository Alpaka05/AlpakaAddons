package net.alpaka.addons.features.fillerpanes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FillerPaneClicksTest {
    @Test
    void blankNamesAreFillers() {
        assertTrue(FillerPaneClicks.isBlankName(" "));
        assertTrue(FillerPaneClicks.isBlankName(""));
        assertTrue(FillerPaneClicks.isBlankName("§7 "));
        assertTrue(FillerPaneClicks.isBlankName("§r"));
    }

    @Test
    void namedPanesAreNot() {
        assertFalse(FillerPaneClicks.isBlankName("Black Stained Glass Pane"));
        assertFalse(FillerPaneClicks.isBlankName("§aClose"));
        assertFalse(FillerPaneClicks.isBlankName("§cLocked"));
    }

    @Test
    void coloredFillersCountInKnownMenus() {
        for (String title : new String[]{"Bazaar ➜ Oddities", "Bazaar ➜ Woods & Fishes", "Special Bazaar",
                "Auctions Browser", "(1/50) Auctions Browser", "Auctions: \"hyperion\"", "Anvil", "Reforge Item",
                "Salvage Item", "Salvage Items", "The Forge", "Experimentation Table", "Ultrasequencer ➜ Stakes",
                "Tasks ➜ Mining", "Essence Shop ➜ Dragon Essence S", "Guide ➜ Starter", "§8Anvil "}) {
            assertTrue(FillerPaneClicks.isFiller(false, " ", false, title), title);
        }
    }

    @Test
    void coloredPanesThatSaySomethingAreButtons() {
        assertFalse(FillerPaneClicks.isFiller(false, "§6Item to Upgrade", true, "Anvil"));
        assertFalse(FillerPaneClicks.isFiller(false, "§7No pending experiment", false, "Experimentation Table"));
        assertFalse(FillerPaneClicks.isFiller(false, " ", true, "Anvil"));
    }

    @Test
    void coloredPanesOfOtherMenusTakeClicks() {
        for (String title : new String[]{"Correct all the panes!", "Change all to same color!", "Click in order!",
                "Click the button on time!", "Ultrasequencer (Metaphysical)", "Chronomatron (High)", "Superpairs (Grand)",
                "Fossil Excavator", "Tune Frequency", "Upgrade Signal Strength", "Harp - Amazing Grace", "Snake",
                "Tic Tac Toe", "Navigate the maze!", "Some New Menu", ""}) {
            assertFalse(FillerPaneClicks.isFiller(false, " ", false, title), title);
            // The black ones are ignored in every menu, as before.
            assertTrue(FillerPaneClicks.isFiller(true, " ", false, title), title);
        }
    }
}

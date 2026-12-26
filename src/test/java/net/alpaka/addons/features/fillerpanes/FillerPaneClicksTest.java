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
    void coloredFillersCountInMenus() {
        for (String title : new String[]{"Bazaar ➜ Oddities", "Auctions Browser", "Anvil", "Harpy ➜ Instant Buy",
                "Ultrasequencer ➜ Stakes", "Superpairs Rewards", "Experimentation Table"}) {
            assertTrue(FillerPaneClicks.isFiller(false, " ", false, title), title);
        }
    }

    @Test
    void coloredPanesThatSaySomethingAreButtons() {
        assertFalse(FillerPaneClicks.isFiller(false, "§cLocked Page", true, "Storage"));
        assertFalse(FillerPaneClicks.isFiller(false, "§7Empty Equipment Slot", false, "Your Equipment and Stats"));
        assertFalse(FillerPaneClicks.isFiller(false, " ", true, "Some Menu"));
    }

    @Test
    void coloredPanesOfMinigamesTakeClicks() {
        for (String title : new String[]{"Correct all the panes!", "Change all to same color!", "Click in order!",
                "Click the button on time!", "Ultrasequencer (Metaphysical)", "Chronomatron (High)", "Superpairs (Grand)",
                "Fossil Excavator", "Tune Frequency", "Upgrade Signal Strength", "Harp - Amazing Grace", "Snake",
                "Eat 8 apples to win!", "Tic Tac Toe", "Navigate the maze!", "§8Snake "}) {
            assertFalse(FillerPaneClicks.isFiller(false, " ", false, title), title);
            // The black ones around the board stay ignored, as before.
            assertTrue(FillerPaneClicks.isFiller(true, " ", false, title), title);
        }
    }
}

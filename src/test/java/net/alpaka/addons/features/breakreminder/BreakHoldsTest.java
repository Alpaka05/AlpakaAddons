package net.alpaka.addons.features.breakreminder;

import net.alpaka.addons.utils.SkyblockUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The lines that end a run, cleaned the way the chat listener cleans them, and the lines that must
 * not end one. The dungeon lines and the friend list are Hypixel's own, from the maintainer's game
 * logs; no Kuudra run is in them, so its lines follow SkyHanni's patterns for the same messages.
 */
class BreakHoldsTest {

    /** As the chat listener reads a message: colour codes off, then line by line. */
    private static boolean endsDungeonRun(String raw) {
        for (String line : SkyblockUtils.cleanColor(raw).split("\n")) {
            if (BreakHolds.endsDungeonRun(line)) return true;
        }
        return false;
    }

    private static boolean endsKuudraRun(String raw) {
        for (String line : SkyblockUtils.cleanColor(raw).split("\n")) {
            if (BreakHolds.endsKuudraRun(line)) return true;
        }
        return false;
    }

    /** The summary's title and second heading at the end of a run. */
    @ParameterizedTest
    @ValueSource(strings = {
            "                          The Catacombs - Floor V",
            "                     Master Mode The Catacombs - Floor VII",
            "                          The Catacombs - Entrance",
            "§f                             §6> §e§lEXTRA STATS §6<",
    })
    void theRunSummaryEndsADungeonRun(String raw) {
        assertTrue(endsDungeonRun(raw), raw);
    }

    /** The same names in other places: a friend list, someone's chat, the score line before the summary. */
    @ParameterizedTest
    @ValueSource(strings = {
            "§bJqnxc §eis in SkyBlock - The Catacombs - Floor VII",
            "§biusearchbtwmeow §eis in SkyBlock - Master Mode The Catacombs - §4[MM] §eFloor VII",
            "§7[302] §b[MVP§c+§b] Someone§f: The Catacombs - Floor VII",
            "§9Party §8> §b[MVP§c+§b] Someone§f: > EXTRA STATS <",
            "Team Score: 301 (S+)",
    })
    void otherLinesNamingTheFloorDoNot(String raw) {
        assertFalse(endsDungeonRun(raw), raw);
    }

    @Test
    void aFriendListOfManyLinesDoesNotEndTheRun() {
        String friends = "§9§m-----------------------------------------------------\n"
                + "                          §6Friends (Page 1 of 31) >>\n"
                + "§bJqnxc §eis in SkyBlock - The Catacombs - Floor VII\n"
                + "§6Lacoste257 §eis in SkyBlock - Master Mode The Catacombs - §4[MM] §eFloor V\n"
                + "§9§m-----------------------------------------------------";
        assertFalse(endsDungeonRun(friends));
    }

    @Test
    void kuudraDownEndsAKuudraRun() {
        assertTrue(endsKuudraRun("§f                                 §6§lKUUDRA DOWN!"));
        assertTrue(endsKuudraRun("§e§lKUUDRA DOWN!"));
        assertFalse(endsKuudraRun("§9Party §8> §b[MVP§c+§b] Someone§f: KUUDRA DOWN!"));
        assertFalse(endsKuudraRun("§6FreshTools §eis in SkyBlock - Kuudra's Hollow - Infernal Tier"));
    }

    @Test
    void theSidebarZoneTellsAKuudraRun() {
        assertTrue(BreakHolds.isKuudraZone(SkyblockUtils.cleanColor(" §7⏣ §cKuudra's Hollow §8(T5)")));
        assertTrue(BreakHolds.isKuudraZone("⏣ Kuudra’s Hollow (T1)"));
        assertFalse(BreakHolds.isKuudraZone("⏣ Crimson Isle"));
        assertFalse(BreakHolds.isKuudraZone("⏣ Dragontail"));
    }
}

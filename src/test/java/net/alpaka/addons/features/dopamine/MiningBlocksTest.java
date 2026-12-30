package net.alpaka.addons.features.dopamine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiningBlocksTest {

    @Test
    void knowsTheBlocks() {
        assertEquals("Jade", MiningBlocks.byPath("lime_stained_glass").name());
        assertEquals(MiningBlocks.byPath("lime_stained_glass"), MiningBlocks.byPath("lime_stained_glass_pane"));
        assertEquals("Sapphire", MiningBlocks.byPath("light_blue_stained_glass").name());
        assertEquals("Titanium", MiningBlocks.byPath("polished_diorite").name());
        assertEquals(MiningBlocks.Group.ORES, MiningBlocks.byPath("deepslate_diamond_ore").group());
        assertNull(MiningBlocks.byPath("pink_stained_glass"), "no gemstone has this color");
        assertNull(MiningBlocks.byPath("glass"));
        assertNull(MiningBlocks.byPath("bedrock"));
    }

    @Test
    void aBreakLeavesNothingToMine() {
        MiningBlocks.Kind mithril = MiningBlocks.byPath("prismarine");
        assertTrue(MiningBlocks.isBroken(mithril, "bedrock"));
        assertTrue(MiningBlocks.isBroken(MiningBlocks.byPath("lime_stained_glass"), "cave_air"));
        assertFalse(MiningBlocks.isBroken(mithril, "polished_diorite"), "a Titanium came up");
        assertFalse(MiningBlocks.isBroken(mithril, "light_blue_wool"));
    }

    @Test
    void theOldMinesLeaveStoneBehind() {
        MiningBlocks.Kind ore = MiningBlocks.byPath("gold_ore");
        assertTrue(MiningBlocks.isBroken(ore, "stone"));
        assertTrue(MiningBlocks.isBroken(ore, "cobblestone"));
        assertFalse(MiningBlocks.isBroken(ore, "diamond_ore"));
    }
}

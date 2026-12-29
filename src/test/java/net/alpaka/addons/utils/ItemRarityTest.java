package net.alpaka.addons.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ItemRarityTest {

    @Test
    void readsTheRarityLine() {
        assertEquals(0xFFFFFFFF, ItemRarity.colorOfLine("COMMON"));
        assertEquals(0xFF55FF55, ItemRarity.colorOfLine("UNCOMMON SWORD"));
        assertEquals(0xFF5555FF, ItemRarity.colorOfLine("RARE FISHING ROD"));
        assertEquals(0xFFAA00AA, ItemRarity.colorOfLine("EPIC DUNGEON BOW"));
        assertEquals(0xFFFFAA00, ItemRarity.colorOfLine("LEGENDARY DUNGEON SWORD"));
        assertEquals(0xFF55FFFF, ItemRarity.colorOfLine("DIVINE DRILL"));
        assertEquals(0xFFFF5555, ItemRarity.colorOfLine("SPECIAL"));
        assertEquals(0xFFFF5555, ItemRarity.colorOfLine("VERY SPECIAL HATCESSORY"));
    }

    @Test
    void readsARecombobulatedOrShinyItem() {
        assertEquals(0xFFFF55FF, ItemRarity.colorOfLine("§d§l§ka§r §d§l§d§lMYTHIC DUNGEON SWORD §d§l§ka"));
        assertEquals(0xFFFF55FF, ItemRarity.colorOfLine("a MYTHIC a"));
        assertEquals(0xFFFFAA00, ItemRarity.colorOfLine("a SHINY LEGENDARY DUNGEON HELMET a"));
    }

    @Test
    void leavesOtherLinesAlone() {
        assertEquals(0, ItemRarity.colorOfLine(""));
        assertEquals(0, ItemRarity.colorOfLine("Damage: +260"));
        assertEquals(0, ItemRarity.colorOfLine("Drops from RARE mobs"));
        assertEquals(0, ItemRarity.colorOfLine("RARE drops are more common."));
        assertEquals(0, ItemRarity.colorOfLine("COMMONER"));
        assertEquals(0, ItemRarity.colorOfLine("Ability: Wither Impact RIGHT CLICK"));
    }
}

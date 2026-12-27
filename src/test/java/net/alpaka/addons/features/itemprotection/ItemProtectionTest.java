package net.alpaka.addons.features.itemprotection;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemProtectionTest {
    @Test
    void menusThatTakeItemsByTitle() {
        assertTrue(ItemProtectionFeature.takesItems("Trades"));
        assertTrue(ItemProtectionFeature.takesItems("Salvage Items"));
        assertTrue(ItemProtectionFeature.takesItems("Salvage Item"));
        assertTrue(ItemProtectionFeature.takesItems("Create BIN Auction"));
        assertTrue(ItemProtectionFeature.takesItems("Co-op Auction House"));
        assertTrue(ItemProtectionFeature.takesItems("You                  Steve"));
        assertTrue(ItemProtectionFeature.takesItems("  You                  Steve  "));
        assertFalse(ItemProtectionFeature.takesItems("Your Bags"));
        assertFalse(ItemProtectionFeature.takesItems("You Died"));
        assertFalse(ItemProtectionFeature.takesItems("Ender Chest (1/9)"));
        assertFalse(ItemProtectionFeature.takesItems("Storage"));
        assertFalse(ItemProtectionFeature.takesItems("Wardrobe (1/2)"));
        assertFalse(ItemProtectionFeature.takesItems("Bazaar ➜ Mining"));
    }

    @Test
    void onlyTheAuctionMenusThatSellTakeItems() {
        assertTrue(ItemProtectionFeature.takesItems("Auction House"));
        assertTrue(ItemProtectionFeature.takesItems("Create Auction"));
        assertFalse(ItemProtectionFeature.takesItems("Auctions Browser"));
        assertFalse(ItemProtectionFeature.takesItems("Auctions: \"Hyperion\""));
        assertFalse(ItemProtectionFeature.takesItems("Auction View"));
        assertFalse(ItemProtectionFeature.takesItems("BIN Auction View"));
        assertFalse(ItemProtectionFeature.takesItems("Manage Auctions"));
    }

    @Test
    void shopsByTheirSellSlot() {
        assertTrue(ItemProtectionFeature.isShopSlot("Sell Item",
                List.of("Click items in your inventory to sell", "them to this Shop!")));
        assertTrue(ItemProtectionFeature.isShopSlot("Hyperion", List.of("Cost", "1,000 Coins", "", "Click to buyback!")));
        assertFalse(ItemProtectionFeature.isShopSlot("Close", List.of()));
        assertFalse(ItemProtectionFeature.isShopSlot("Enchanted Diamond", List.of("Cost", "Click to trade!")));
    }

    @Test
    void petUuidFromPetInfo() {
        String info = "{\"type\":\"ENDER_DRAGON\",\"tier\":\"LEGENDARY\",\"uuid\":\"8f1c2a3b-1234-4abc-9def-0123456789ab\",\"active\":false}";
        assertEquals("8f1c2a3b-1234-4abc-9def-0123456789ab", ProtectedItems.petUuid(info));
        assertEquals("", ProtectedItems.petUuid("{\"type\":\"BEE\"}"));
        assertEquals("", ProtectedItems.petUuid(""));
    }

    @Test
    void storeRoundTrips() {
        Set<String> uuids = Set.of("a1b2c3d4-0000-4000-8000-000000000001");
        assertEquals(uuids, ProtectedItems.parse(ProtectedItems.serialize(uuids)));
        assertEquals(Set.of(), ProtectedItems.parse("{}"));
    }

    @Test
    void brokenStoreThrowsInsteadOfReadingAsEmpty() {
        // An empty list would be saved over the file at the next toggle; a throw gets it moved aside.
        assertThrows(RuntimeException.class, () -> ProtectedItems.parse(""));
        assertThrows(RuntimeException.class, () -> ProtectedItems.parse("[]"));
        assertThrows(RuntimeException.class, () -> ProtectedItems.parse("{\"uuids\":[\"a1b2"));
        assertThrows(RuntimeException.class, () -> ProtectedItems.parse("{\"uuids\":\"a1b2\"}"));
    }
}

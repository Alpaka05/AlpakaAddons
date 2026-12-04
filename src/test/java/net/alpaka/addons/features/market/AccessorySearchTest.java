package net.alpaka.addons.features.market;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccessorySearchTest {
    @Test
    void knowsTheBagByItsTitle() {
        assertTrue(AccessorySearch.isBagTitle("Accessory Bag"));
        assertTrue(AccessorySearch.isBagTitle("Accessory Bag (1/6)"));
        assertTrue(AccessorySearch.isBagTitle("(1/6) Accessory Bag"));
        assertTrue(AccessorySearch.isBagTitle("(12/12) Accessory Bag"));
        assertFalse(AccessorySearch.isBagTitle("(1/2) Accessory Bag Thaumaturgy"));
        assertFalse(AccessorySearch.isBagTitle("Accessory Bag Thaumaturgy"));
        assertFalse(AccessorySearch.isBagTitle("Auctions Browser"));
        assertFalse(AccessorySearch.isBagTitle(null));
    }
}

package net.alpaka.addons.features.hideplayers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HidePlayersFeatureTest {

    @Test
    void radiusIncludesItsEdge() {
        assertTrue(HidePlayersFeature.isWithin(0.0, 2.0f));
        assertTrue(HidePlayersFeature.isWithin(4.0, 2.0f));
        assertFalse(HidePlayersFeature.isWithin(4.01, 2.0f));
    }

    @Test
    void distanceSnapsToHalfBlocksWithinRange() {
        assertEquals(2.0f, HidePlayersFeature.snapDistance(2.1f));
        assertEquals(2.5f, HidePlayersFeature.snapDistance(2.4f));
        assertEquals(HidePlayersFeature.MIN_DISTANCE, HidePlayersFeature.snapDistance(0.0f));
        assertEquals(HidePlayersFeature.MAX_DISTANCE, HidePlayersFeature.snapDistance(100.0f));
    }

    @Test
    void opacityComesFromWholePercent() {
        assertEquals(0.25f, HidePlayersFeature.snapOpacity(25.3f), 1e-6f);
        assertEquals(HidePlayersFeature.MIN_OPACITY, HidePlayersFeature.snapOpacity(0.0f), 1e-6f);
        assertEquals(HidePlayersFeature.MAX_OPACITY, HidePlayersFeature.snapOpacity(100.0f), 1e-6f);
    }
}

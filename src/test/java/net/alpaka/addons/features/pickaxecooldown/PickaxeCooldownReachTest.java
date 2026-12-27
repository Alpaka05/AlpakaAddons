package net.alpaka.addons.features.pickaxecooldown;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** How much room text under the crosshair has to leave for the ring or bar. */
class PickaxeCooldownReachTest {

    @Test
    void reachesToTheOuterEdgeOfTheDrawnShape() {
        assertEquals(12.0f, PickaxeCooldownFeature.reachBelowCrosshair(PickaxeCooldownFeature.STYLE_BAR, 2.0f));
        assertEquals(11.0f, PickaxeCooldownFeature.reachBelowCrosshair(PickaxeCooldownFeature.STYLE_RING, 2.0f));
    }

    @Test
    void clampsAThicknessTheSliderCannotReach() {
        assertEquals(14.0f, PickaxeCooldownFeature.reachBelowCrosshair(PickaxeCooldownFeature.STYLE_BAR, 99.0f));
    }
}

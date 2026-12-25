package net.alpaka.addons.features.healthbar;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** How high the wide hearts reach: the attached inventory HUD sits right on top of that. */
class WideHealthBarStackTest {
    @Test
    void oneRowEndsWhereVanillasFirstRowDoes() {
        assertEquals(39, WideHealthBarFeature.stackTop(1, false));
    }

    @Test
    void everyFurtherRowAddsItsPitch() {
        assertEquals(49, WideHealthBarFeature.stackTop(2, false));
        // Three rows are squeezed to nine pixels each.
        assertEquals(57, WideHealthBarFeature.stackTop(3, false));
    }

    @Test
    void airBubblesTakeOneMoreRow() {
        assertEquals(49, WideHealthBarFeature.stackTop(1, true));
        assertEquals(59, WideHealthBarFeature.stackTop(2, true));
    }
}

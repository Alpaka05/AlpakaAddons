package net.alpaka.addons.client.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TrueTypeBoldTest {
    @Test
    void boldCopiesSitAboutHalfAGuiPixelApartOnWholeTexels() {
        // One screen pixel at GUI scale 2, two at scale 3 and 4: always overlapping copies.
        assertEquals(0.5f, TrueTypeBold.offset(2.0f));
        assertEquals(2.0f / 3.0f, TrueTypeBold.offset(3.0f));
        assertEquals(0.5f, TrueTypeBold.offset(4.0f));
    }

    @Test
    void aFontOnTheGuiGridKeepsVanillasOffset() {
        assertEquals(1.0f, TrueTypeBold.offset(1.0f));
        assertEquals(1.0f, TrueTypeBold.offset(0.5f));
        assertEquals(1.0f, TrueTypeBold.offset(Float.NaN));
    }

    @Test
    void theShadowFallsAsFarAsTheBoldCopy() {
        TrueTypeBold.Info info = new TrueTypeBold.Info(5.0f, TrueTypeBold.offset(4.0f), TrueTypeBold.offset(4.0f));
        assertEquals(0.5f, info.getShadowOffset());
        assertEquals(0.5f, info.getBoldOffset());
        assertEquals(5.5f, info.getAdvance(true));
        assertEquals(5.0f, info.getAdvance(false));
    }
}

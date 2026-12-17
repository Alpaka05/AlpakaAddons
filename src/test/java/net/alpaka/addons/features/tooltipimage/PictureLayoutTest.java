package net.alpaka.addons.features.tooltipimage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PictureLayoutTest {

    @Test
    void theScaleSettingStaysInItsRange() {
        assertEquals(1, PictureLayout.clampScale(0));
        assertEquals(1, PictureLayout.clampScale(-4));
        assertEquals(3, PictureLayout.clampScale(3));
        assertEquals(6, PictureLayout.clampScale(6));
        assertEquals(6, PictureLayout.clampScale(40));
    }

    @Test
    void theWantedScaleWhenThePictureFits() {
        // A six-row chest menu with the inventory, 176 x 221 GUI pixels.
        assertEquals(3, PictureLayout.scale(176, 221, 3, 8192));
        assertEquals(6, PictureLayout.scale(176, 221, 6, 8192));
        // A size of nothing still gets a scale rather than a division by zero.
        assertEquals(3, PictureLayout.scale(0, 0, 3, 8192));
    }

    @Test
    void aLongTooltipIsTakenSmallerInsteadOfFailing() {
        // A Hypixel lore of some 300 lines: 10 GUI pixels a line, plus the margins.
        int height = PictureLayout.tooltipCanvas(300 * 10);
        assertEquals(3024, height);
        assertEquals(2, PictureLayout.scale(250, height, 6, 8192));
        assertEquals(1, PictureLayout.scale(250, height, 6, 4096));
        // Not even one pixel per GUI pixel fits.
        assertEquals(0, PictureLayout.scale(250, 10_000, 3, 8192));
        assertEquals(0, PictureLayout.scale(250, 100, 3, 0));
    }

    @Test
    void theTooltipCanvasHasRoomForTheFrameOnEverySide() {
        assertEquals(124, PictureLayout.tooltipCanvas(100));
        assertEquals(24, PictureLayout.tooltipCanvas(0));
    }

    @Test
    void chestHeightsMatchTheChestTexture() {
        // Title strip 17, 18 a row, then the bottom edge (7) or the player's part (96), as ContainerScreen draws it.
        assertEquals(17 + 18 + 7, PictureLayout.chestHeight(1, false));
        assertEquals(132, PictureLayout.chestHeight(6, false));
        assertEquals(221, PictureLayout.chestHeight(6, true));
        assertEquals(167, PictureLayout.chestHeight(3, true));
    }

    @Test
    void contentBoundsFindTheDrawnPart() {
        int w = 5, h = 4;
        int[] argb = new int[w * h];
        assertNull(PictureLayout.contentBounds(argb, w, h));

        argb[1 * w + 1] = 0x10FFFFFF;
        argb[2 * w + 3] = 0xFF000000;
        assertArrayEquals(new int[] {1, 1, 4, 3}, PictureLayout.contentBounds(argb, w, h));

        // Transparent but colored pixels do not count: only alpha decides.
        argb[0] = 0x00FF00FF;
        assertArrayEquals(new int[] {1, 1, 4, 3}, PictureLayout.contentBounds(argb, w, h));

        argb[w * h - 1] = 0x01000000;
        assertArrayEquals(new int[] {1, 1, 5, 4}, PictureLayout.contentBounds(argb, w, h));
    }

    @Test
    void cropKeepsTheRowsInOrder() {
        int w = 4;
        int[] argb = {
                0, 0, 0, 0,
                0, 1, 2, 0,
                0, 3, 4, 0,
        };
        assertArrayEquals(new int[] {1, 2, 3, 4}, PictureLayout.crop(argb, w, new int[] {1, 1, 3, 3}));
        assertArrayEquals(argb, PictureLayout.crop(argb, w, new int[] {0, 0, 4, 3}));
    }

    @Test
    void straightAlphaUndoesTheGuiBlending() {
        assertEquals(0, PictureLayout.straightAlpha(0));
        // Fully transparent is transparent black, whatever color was left behind.
        assertEquals(0, PictureLayout.straightAlpha(0x00FFFFFF));
        // Opaque pixels are already straight.
        assertEquals(0xFF123456, PictureLayout.straightAlpha(0xFF123456));
        // Vanilla's tooltip background, 0xF0100010, over transparent black: stored as color times 240/255.
        int stored = premultiply(0xF0100010);
        assertEquals(0xF0100010, PictureLayout.straightAlpha(stored));
        // Half-covered white text edge.
        assertEquals(0x80FFFFFF, PictureLayout.straightAlpha(0x80808080));
        // A channel above its alpha cannot come from blending; it stays at white rather than wrapping.
        assertEquals(0x10FFFFFF, PictureLayout.straightAlpha(0x10FFFFFF));
    }

    @Test
    void straightAlphaRoundTripsEveryAlphaForMidGrey() {
        for (int a = 1; a < 255; a++) {
            int stored = premultiply((a << 24) | 0x808080);
            int back = PictureLayout.straightAlpha(stored);
            assertEquals(a, back >>> 24);
            // Premultiplying rounds away up to half a step of the alpha; dividing can only get that close.
            int tolerance = (int) Math.ceil(255.0 / a);
            int red = (back >> 16) & 0xFF;
            if (Math.abs(red - 0x80) > tolerance) {
                throw new AssertionError("alpha " + a + ": red " + red);
            }
        }
    }

    /** What the GUI's blending leaves in a target cleared to transparent black. */
    private static int premultiply(int argb) {
        int a = argb >>> 24;
        int r = Math.round(((argb >> 16) & 0xFF) * a / 255.0f);
        int g = Math.round(((argb >> 8) & 0xFF) * a / 255.0f);
        int b = Math.round((argb & 0xFF) * a / 255.0f);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}

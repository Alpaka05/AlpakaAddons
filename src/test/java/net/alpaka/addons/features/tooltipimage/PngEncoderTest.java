package net.alpaka.addons.features.tooltipimage;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The encoder's output read back by an independent PNG decoder (the JDK's), pixel for pixel. */
class PngEncoderTest {

    @Test
    void noisePicturesComeBackExactly() throws IOException {
        Random random = new Random(613);
        for (int[] size : new int[][] {{1, 1}, {7, 3}, {3, 7}, {64, 1}, {1, 64}, {33, 17}}) {
            int[] argb = new int[size[0] * size[1]];
            for (int i = 0; i < argb.length; i++) argb[i] = random.nextInt();
            assertRoundTrip(argb, size[0], size[1]);
        }
    }

    @Test
    void aTooltipLikePictureComesBackExactlyAndSmall() throws IOException {
        // The shape of a tooltip at 3x: a transparent margin, a translucent dark box with a purple
        // border, colored text rows. Gradients and runs make every row filter worth trying.
        int w = 300, h = 180;
        int[] argb = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int pixel = 0;
                boolean box = x >= 9 && x < w - 9 && y >= 9 && y < h - 9;
                boolean border = box && (x < 12 || x >= w - 12 || y < 12 || y >= h - 12);
                if (border) pixel = 0xFF000000 | (0x50 + (y * 0x2D / h)) << 16 | 0x00 << 8 | 0xFF;
                else if (box) pixel = 0xF0100010;
                if (box && !border && (y / 3) % 4 == 1 && (x / 3) % 3 != 0) pixel = 0xFFFFAA00;
                argb[y * w + x] = pixel;
            }
        }
        byte[] png = assertRoundTrip(argb, w, h);
        assertTrue(png.length < w * h / 4, "a tooltip packs to a fraction of its raw size, was " + png.length);
    }

    @Test
    void theFileStartsLikeEveryPng() {
        byte[] png = PngEncoder.encode(new int[] {0xFFFFFFFF}, 1, 1);
        assertEquals((byte) 0x89, png[0]);
        assertEquals('P', png[1]);
        assertEquals('N', png[2]);
        assertEquals('G', png[3]);
        // IHDR right after the signature, so a picture can be recognized from its first bytes.
        assertEquals("IHDR", new String(png, 12, 4, java.nio.charset.StandardCharsets.US_ASCII));
    }

    @Test
    void impossibleSizesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> PngEncoder.encode(new int[4], 0, 4));
        assertThrows(IllegalArgumentException.class, () -> PngEncoder.encode(new int[4], 2, -2));
        assertThrows(IllegalArgumentException.class, () -> PngEncoder.encode(new int[3], 2, 2));
    }

    private static byte[] assertRoundTrip(int[] argb, int w, int h) throws IOException {
        byte[] png = PngEncoder.encode(argb, w, h);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        assertNotNull(image, "not readable as a PNG");
        assertEquals(w, image.getWidth());
        assertEquals(h, image.getHeight());
        assertTrue(image.getColorModel().hasAlpha());
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int expected = argb[y * w + x];
                int actual = image.getRGB(x, y);
                if (expected != actual) {
                    throw new AssertionError(String.format("%dx%d picture, pixel %d,%d: expected %08X, got %08X", w, h, x, y, expected, actual));
                }
            }
        }
        return png;
    }
}

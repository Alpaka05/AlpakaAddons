package net.alpaka.addons.features.inventorybackground;

import com.mojang.blaze3d.platform.NativeImage;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryBackgroundTest {

    private static byte[] encode(BufferedImage image, String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format, out));
        return out.toByteArray();
    }

    private static BufferedImage solid(int width, int height, int rgb) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) image.setRGB(x, y, rgb);
        }
        return image;
    }

    @Test
    void readsPngWithItsColors() throws IOException {
        try (NativeImage image = InventoryBackground.decode(encode(solid(8, 4, 0xFF0000), "png"))) {
            assertNotNull(image);
            assertEquals(8, image.getWidth());
            assertEquals(4, image.getHeight());
            assertEquals(0xFFFF0000, image.getPixel(3, 2));
        }
    }

    @Test
    void readsJpg() throws IOException {
        try (NativeImage image = InventoryBackground.decode(encode(solid(16, 9, 0x2050A0), "jpg"))) {
            assertNotNull(image);
            assertEquals(16, image.getWidth());
            assertEquals(9, image.getHeight());
        }
    }

    @Test
    void scalesHugePicturesDown() throws IOException {
        try (NativeImage image = InventoryBackground.decode(encode(solid(7680, 4320, 0x00FF00), "png"))) {
            assertNotNull(image);
            assertEquals(3840, image.getWidth());
            assertEquals(2160, image.getHeight());
            assertEquals(0xFF00FF00, image.getPixel(1000, 1000));
        }
    }

    @Test
    void choiceFallsBackToWhatIsThere() {
        List<String> saved = List.of("a.png", "b.jpg");
        assertEquals("b.jpg", InventoryBackground.effectiveChoice("b.jpg", saved));
        assertEquals(InventoryBackground.PACK_CHOICE, InventoryBackground.effectiveChoice(InventoryBackground.PACK_CHOICE, saved));
        assertEquals("a.png", InventoryBackground.effectiveChoice("deleted.png", saved), "a removed file falls back to the first");
        assertEquals("a.png", InventoryBackground.effectiveChoice("", saved));
        assertEquals(InventoryBackground.PACK_CHOICE, InventoryBackground.effectiveChoice("", List.of()), "nothing saved means the pack");
    }

    @Test
    void onlyPictureFilesCount() {
        assertTrue(InventoryBackground.isImageName("Sunset.JPG"));
        assertTrue(InventoryBackground.isImageName("a.jpeg"));
        assertFalse(InventoryBackground.isImageName(".DS_Store"));
        assertFalse(InventoryBackground.isImageName("notes.txt"));
    }

    @Test
    void rejectsSomethingElse() {
        assertNull(InventoryBackground.decode("not an image".getBytes()));
    }
}

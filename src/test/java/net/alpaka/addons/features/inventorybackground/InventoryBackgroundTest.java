package net.alpaka.addons.features.inventorybackground;

import com.mojang.blaze3d.platform.NativeImage;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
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
    void targetSizeMatchesCoverViewportWithoutUpscaling() {
        assertArrayEquals(new int[]{1920, 1080}, InventoryBackground.targetSize(3840, 2160, 1920, 1080, 3840));
        assertArrayEquals(new int[]{2560, 1440}, InventoryBackground.targetSize(3840, 2160, 2560, 1440, 3840));
        // 16:9 photo covering a 16:10 Retina display preserves aspect ratio at native height.
        assertArrayEquals(new int[]{3492, 1964}, InventoryBackground.targetSize(3840, 2160, 3024, 1964, 3840));
        // Smaller photo is never upscaled.
        assertArrayEquals(new int[]{1280, 720}, InventoryBackground.targetSize(1280, 720, 2560, 1440, 3840));
        // Zero target dimensions fall back to maxSide only.
        assertArrayEquals(new int[]{3840, 2160}, InventoryBackground.targetSize(7680, 4320, 0, 0, 3840));
        // Huge viewport still obeys maxSide.
        assertArrayEquals(new int[]{3840, 2160}, InventoryBackground.targetSize(7680, 4320, 5120, 2880, 3840));
    }

    @Test
    void decodePixelsZeroCopyAndDownscaledSlices() throws IOException {
        byte[] png = encode(solid(64, 36, 0x336699), "png");

        // Fits target -> adopts stb_image's buffer directly without copying.
        try (InventoryBackground.DecodedImage unscaled = InventoryBackground.decodePixels(png, 1920, 1080, 3840)) {
            assertNotNull(unscaled);
            assertTrue(unscaled.stbOwned);
            assertEquals(64, unscaled.width);
            assertEquals(36, unscaled.height);
            assertEquals(64, unscaled.sourceWidth);
            assertEquals(36, unscaled.sourceHeight);
            ByteBuffer slice = unscaled.rowSlice(10, 4);
            assertEquals(64 * 4 * 4, slice.remaining());
            assertEquals((byte) 0x33, slice.get(0));
            assertEquals((byte) 0x66, slice.get(1));
            assertEquals((byte) 0x99, slice.get(2));
            assertEquals((byte) 0xFF, slice.get(3));
            unscaled.close(); // idempotent close
        }

        // Larger than target -> resizes down and keeps original source dimensions.
        try (InventoryBackground.DecodedImage scaled = InventoryBackground.decodePixels(png, 32, 18, 3840)) {
            assertNotNull(scaled);
            assertFalse(scaled.stbOwned);
            assertEquals(32, scaled.width);
            assertEquals(18, scaled.height);
            assertEquals(64, scaled.sourceWidth);
            assertEquals(36, scaled.sourceHeight);
            ByteBuffer slice = scaled.rowSlice(0, 18);
            assertEquals(32 * 18 * 4, slice.remaining());
            assertEquals((byte) 0x33, slice.get(0));
            assertEquals((byte) 0x66, slice.get(1));
            assertEquals((byte) 0x99, slice.get(2));
            assertEquals((byte) 0xFF, slice.get(3));
        }
    }

    @Test
    void stripsFitWithinVulkanStagingBlockSize() {
        int rows4k = InventoryBackground.rowsPerStrip(3840, 2160);
        assertTrue(rows4k > 0);
        assertTrue((long) rows4k * 3840 * 4 <= InventoryBackground.STRIP_MAX_BYTES);
        assertTrue((long) (rows4k + 1) * 3840 * 4 > InventoryBackground.STRIP_MAX_BYTES);

        // Small textures upload in a single strip.
        assertEquals(64, InventoryBackground.rowsPerStrip(64, 64));
    }

    @Test
    void reloadsOnlyWhenWindowGrowsMateriallyBeyondDecodedSize() {
        // Maximizing from small window to 1440p triggers a sharper reload.
        assertTrue(InventoryBackground.needsSharperTexture(3840, 2160, 854, 480, 2560, 1440, 3840));
        // Small window nudge (< 15%) does not thrash.
        assertFalse(InventoryBackground.needsSharperTexture(3840, 2160, 1920, 1080, 2000, 1125, 3840));
        // Shrinking never reloads.
        assertFalse(InventoryBackground.needsSharperTexture(3840, 2160, 1920, 1080, 1280, 720, 3840));
        // Already at full source resolution never reloads.
        assertFalse(InventoryBackground.needsSharperTexture(1280, 720, 1280, 720, 2560, 1440, 3840));
    }

    @Test
    void choiceFallsBackToWhatIsThere() {
        List<String> saved = List.of("a.png", "b.jpg");
        List<String> noPack = List.of();
        assertEquals("b.jpg", InventoryBackground.effectiveChoice("b.jpg", saved, noPack));
        assertEquals(InventoryBackground.PACK_CHOICE, InventoryBackground.effectiveChoice(InventoryBackground.PACK_CHOICE, saved, noPack));
        assertEquals("a.png", InventoryBackground.effectiveChoice("deleted.png", saved, noPack), "a removed file falls back to the first");
        assertEquals("a.png", InventoryBackground.effectiveChoice("", saved, noPack));
        assertEquals(InventoryBackground.PACK_CHOICE, InventoryBackground.effectiveChoice("", List.of(), noPack), "nothing saved means the pack");
    }

    @Test
    void packPicturesAreChoicesOfTheirOwn() {
        String sunset = InventoryBackground.PACK_FOLDER_CHOICE + "sunset.png";
        String night = InventoryBackground.PACK_FOLDER_CHOICE + "night.jpg";
        List<String> saved = List.of("a.png");
        List<String> pack = List.of(InventoryBackground.PACK_CHOICE, night, sunset);
        assertEquals(sunset, InventoryBackground.effectiveChoice(sunset, saved, pack));
        assertEquals(InventoryBackground.PACK_CHOICE, InventoryBackground.effectiveChoice(InventoryBackground.PACK_CHOICE, saved, pack));
        assertEquals(night, InventoryBackground.effectiveChoice(sunset, saved, List.of(night)),
                "a pack picture that is gone falls back to the pack's next one, not to a saved picture");
        assertEquals(InventoryBackground.PACK_CHOICE, InventoryBackground.effectiveChoice(sunset, saved, List.of()),
                "with no pack pictures loaded, a pack choice stays a pack choice");
        assertEquals(night, InventoryBackground.effectiveChoice("", List.of(), List.of(night, sunset)),
                "nothing saved means the pack's first picture");
    }

    @Test
    void packPicturesAreNamedAndFound() {
        String sunset = InventoryBackground.PACK_FOLDER_CHOICE + "sunset.png";
        assertEquals("Pack: sunset", InventoryBackground.packChoiceName(sunset, true));
        assertEquals("Pack: dark/night", InventoryBackground.packChoiceName(InventoryBackground.PACK_FOLDER_CHOICE + "dark/night.jpg", true));
        assertEquals("Resource Pack", InventoryBackground.packChoiceName(InventoryBackground.PACK_CHOICE, true));
        assertEquals("Resource Pack (None Loaded)", InventoryBackground.packChoiceName(InventoryBackground.PACK_CHOICE, false));
        assertEquals("alpaka:container_backgrounds/sunset.png", InventoryBackground.packImage(sunset).toString());
        assertEquals(InventoryBackground.PACK_IMAGE, InventoryBackground.packImage(InventoryBackground.PACK_CHOICE));
        assertTrue(InventoryBackground.isPackChoice(sunset));
        assertFalse(InventoryBackground.isPackChoice("sunset.png"));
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

    /** A PNG that is only a header declaring its size, as a hostile resource pack could ship. */
    private static byte[] pngHeader(int width, int height) {
        ByteBuffer ihdr = ByteBuffer.allocate(17);
        ihdr.put("IHDR".getBytes(StandardCharsets.US_ASCII)).putInt(width).putInt(height)
                .put((byte) 8).put((byte) 6).put((byte) 0).put((byte) 0).put((byte) 0);
        CRC32 crc = new CRC32();
        crc.update(ihdr.array());
        ByteBuffer png = ByteBuffer.allocate(8 + 4 + 17 + 4);
        png.put(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        png.putInt(13).put(ihdr.array()).putInt((int) crc.getValue());
        return png.array();
    }

    @Test
    void refusesPicturesTooLargeToDecode() {
        assertNull(InventoryBackground.decode(pngHeader(20000, 20000)), "the declared size alone is too large");
        assertNull(InventoryBackground.decode(pngHeader(16384, 16384)), "too many pixels in all");
        assertTrue(InventoryBackground.decodable(7680, 4320));
        assertTrue(InventoryBackground.decodable(16384, 4096));
        assertFalse(InventoryBackground.decodable(16385, 10));
        assertFalse(InventoryBackground.decodable(10, 0));
        assertFalse(InventoryBackground.decodable(16384, 16384));
    }
}

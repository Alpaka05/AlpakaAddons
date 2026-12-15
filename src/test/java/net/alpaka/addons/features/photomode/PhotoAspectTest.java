package net.alpaka.addons.features.photomode;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The photo's frame inside the window: the bars, the crop and the settings file's names. */
class PhotoAspectTest {

    @Test
    void fullIsTheWholePicture() {
        assertArrayEquals(new int[] {0, 0, 1920, 1080}, PhotoAspect.FULL.fit(1920, 1080));
        assertArrayEquals(new int[] {0, 0, 777, 1333}, PhotoAspect.FULL.fit(777, 1333));
    }

    @Test
    void framesKeepTheirShapeWithEqualBars() {
        for (PhotoAspect aspect : PhotoAspect.values()) {
            if (aspect == PhotoAspect.FULL) continue;
            for (int width = 101; width <= 3000; width += 137) {
                for (int height = 97; height <= 2000; height += 113) {
                    int[] frame = aspect.fit(width, height);
                    String at = aspect + " in " + width + "x" + height;
                    // Equal bars: the frame sits in the same place counted from either edge.
                    assertEquals(width, frame[0] * 2 + frame[2], at);
                    assertEquals(height, frame[1] * 2 + frame[3], at);
                    // Bars only on one axis, and the frame never larger than the picture.
                    assertTrue(frame[0] == 0 || frame[1] == 0, at);
                    assertTrue(frame[2] >= 1 && frame[2] <= width && frame[3] >= 1 && frame[3] <= height, at);
                    // The shape is right to within the pixel the parity may cost.
                    double ratio = frame[2] / (double) frame[3];
                    double slack = 2.0 / Math.min(frame[2], frame[3]) * Math.max(ratio, 1.0) + 1e-9;
                    assertEquals(aspect.ratio, ratio, aspect.ratio * slack, at);
                }
            }
        }
    }

    @Test
    void commonWindows() {
        // 16:9 in a 16:9 window needs no bars.
        assertArrayEquals(new int[] {0, 0, 1920, 1080}, PhotoAspect.WIDE.fit(1920, 1080));
        // 2.35:1 in 1080p: 1920 / 2.35 = 817.02, made even with 1080 for equal bars.
        assertArrayEquals(new int[] {0, 131, 1920, 818}, PhotoAspect.CINEMA.fit(1920, 1080));
        // A square in a MacBook's Retina window.
        assertArrayEquals(new int[] {476, 0, 1964, 1964}, PhotoAspect.SQUARE.fit(2916, 1964));
        // 16:9 in a 16:10 window puts the bars at the top and bottom.
        assertArrayEquals(new int[] {0, 60, 1920, 1080}, PhotoAspect.WIDE.fit(1920, 1200));
    }

    @Test
    void emptyPicturesStayEmpty() {
        assertArrayEquals(new int[] {0, 0, 0, 0}, PhotoAspect.SQUARE.fit(0, 0));
        assertArrayEquals(new int[] {0, 0, 0, 500}, PhotoAspect.CINEMA.fit(-3, 500));
    }

    @Test
    void theArrayFormMatches() {
        int[] into = {9, 9, 9, 9};
        for (PhotoAspect aspect : PhotoAspect.values()) {
            aspect.fit(1366, 768, into);
            assertArrayEquals(aspect.fit(1366, 768), into, aspect.name());
        }
    }

    @Test
    void namesInTheFile() {
        for (PhotoAspect aspect : PhotoAspect.values()) assertEquals(aspect, PhotoAspect.byId(aspect.id));
        assertEquals(PhotoAspect.FULL, PhotoAspect.byId("21x9"));
        assertEquals(PhotoAspect.FULL, PhotoAspect.byId(""));
    }
}

package net.alpaka.addons.features.hitmarker;

import net.alpaka.addons.features.hitmarker.HitMarkerShape.Shape;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The X in whole screen pixels: symmetric, clear of the crosshair, and drawn without any pixel
 * twice, which would show as a darker spot while the marker fades.
 */
class HitMarkerShapeTest {

    /** Every size the settings offer, crits and kills a pixel longer. */
    private static final int[][] SIZES = {{2, 2}, {2, 3}, {3, 3}, {3, 4}, {4, 4}, {4, 5}, {5, 5}, {5, 6}};

    @Test
    void eachArmIsADiagonalOfWholeGuiPixels() {
        for (int unit = 1; unit <= 6; unit++) {
            Shape shape = HitMarkerShape.build(unit, 3, 3, 0, 0);
            assertEquals(12, shape.marks().size());
            for (int[] r : shape.marks()) {
                assertEquals(unit, r[2] - r[0]);
                assertEquals(unit, r[3] - r[1]);
                // At rest every pixel sits on the GUI grid, so it lines up with the crosshair's.
                assertEquals(0, Math.floorMod(r[0], unit));
                assertEquals(0, Math.floorMod(r[1], unit));
                // And on the diagonals through the middle pixel.
                int dx = r[0] / unit;
                int dy = r[1] / unit;
                assertEquals(Math.abs(dx), Math.abs(dy), "off the diagonal: " + dx + "," + dy);
            }
        }
    }

    @Test
    void theXIsSymmetricAroundTheMiddlePixel() {
        for (int unit = 1; unit <= 6; unit++) {
            for (int push = 0; push <= 2 * unit; push++) {
                Shape shape = HitMarkerShape.build(unit, 3, 4, push, Math.max(1, (unit + 1) / 3));
                assertSymmetric(shape.marks(), unit);
                assertSymmetric(shape.outline(), unit);
            }
        }
    }

    @Test
    void nothingIsDrawnTwice() {
        for (int unit = 1; unit <= 6; unit++) {
            for (int[] size : SIZES) {
                for (int push = 0; push <= 3 * unit; push++) {
                    // No outline, or as wide as the feature draws it at this scale.
                    for (int outline : new int[]{0, Math.max(1, (unit + 1) / 3)}) {
                        Shape shape = HitMarkerShape.build(unit, size[0], size[1], push, outline);
                        Set<Long> seen = new HashSet<>();
                        for (int[] r : shape.marks()) paint(r, seen);
                        for (int[] r : shape.outline()) paint(r, seen);
                    }
                }
            }
        }
    }

    @Test
    void theOutlineIsAnEvenRingAroundTheArms() {
        for (int unit = 1; unit <= 4; unit++) {
            for (int width = 1; width <= 2; width++) {
                Shape shape = HitMarkerShape.build(unit, 3, 3, unit / 2, width);
                Set<Long> marks = pixels(shape.marks());
                Set<Long> expected = new HashSet<>();
                for (long p : marks) {
                    int x = (int) (p >> 32), y = (int) p;
                    for (int dx = -width; dx <= width; dx++) {
                        for (int dy = -width; dy <= width; dy++) {
                            long q = key(x + dx, y + dy);
                            if (!marks.contains(q)) expected.add(q);
                        }
                    }
                }
                assertEquals(expected, pixels(shape.outline()), "unit " + unit + ", width " + width);
            }
        }
    }

    @Test
    void theXStaysClearOfTheCrosshair() {
        // The crosshair's arms reach four GUI pixels out from its middle pixel, along the axes.
        for (int unit = 1; unit <= 6; unit++) {
            Set<Long> crosshair = new HashSet<>();
            crosshair.addAll(pixels(List.of(new int[]{-4 * unit, 0, 5 * unit, unit})));
            crosshair.addAll(pixels(List.of(new int[]{0, -4 * unit, unit, 5 * unit})));
            for (int[] size : SIZES) {
                Shape shape = HitMarkerShape.build(unit, size[0], size[1], 0, Math.max(1, (unit + 1) / 3));
                for (long p : pixels(shape.marks())) assertFalse(crosshair.contains(p), "an arm covers the crosshair");
                for (long p : pixels(shape.outline())) assertFalse(crosshair.contains(p), "the outline covers the crosshair");
            }
        }
    }

    @Test
    void thePushMovesTheArmsOutward() {
        int unit = 3;
        int last = -1;
        for (int push = 0; push <= 9; push++) {
            Shape shape = HitMarkerShape.build(unit, 3, 3, push, 0);
            int nearest = Integer.MAX_VALUE;
            for (int[] r : shape.marks()) {
                if (r[0] >= unit) nearest = Math.min(nearest, r[0]);
            }
            assertTrue(nearest > last, "push " + push + " did not move the arms out");
            last = nearest;
        }
    }

    private static void assertSymmetric(List<int[]> rects, int unit) {
        Set<Long> all = pixels(rects);
        for (long p : all) {
            int x = (int) (p >> 32), y = (int) p;
            // Mirrored through the middle of the middle pixel, which spans 0 to unit.
            assertTrue(all.contains(key(unit - 1 - x, y)), "not mirrored left and right");
            assertTrue(all.contains(key(x, unit - 1 - y)), "not mirrored up and down");
        }
    }

    private static void paint(int[] r, Set<Long> seen) {
        assertTrue(r[0] < r[2] && r[1] < r[3], "empty rectangle");
        for (int x = r[0]; x < r[2]; x++) {
            for (int y = r[1]; y < r[3]; y++) {
                assertTrue(seen.add(key(x, y)), "pixel " + x + "," + y + " drawn twice");
            }
        }
    }

    private static Set<Long> pixels(List<int[]> rects) {
        Set<Long> out = new HashSet<>();
        for (int[] r : rects) {
            for (int x = r[0]; x < r[2]; x++) {
                for (int y = r[1]; y < r[3]; y++) out.add(key(x, y));
            }
        }
        return out;
    }

    private static long key(int x, int y) {
        return ((long) x << 32) | (y & 0xFFFFFFFFL);
    }
}

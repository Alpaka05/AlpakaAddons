package net.alpaka.addons.features.hitmarker;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * The X as rectangles of whole screen pixels, so it is drawn as crisply as the crosshair it sits
 * around.
 *
 * Each arm is a diagonal row of the crosshair's own pixels (one GUI pixel, {@code unit} screen
 * pixels square), corner to corner, which is the one slant pixel art draws without jaggies. The
 * push moves the arms outward by whole screen pixels rather than GUI pixels, so the pop has a few
 * steps more at a large GUI scale and still never lands between two pixels.
 *
 * The optional outline is a thin dark ring around each arm, cut so that no two of its rectangles
 * overlap each other or the arm: while the marker fades, everything is drawn half transparent, and
 * any overlap would show as a darker spot or a dark arm.
 */
final class HitMarkerShape {

    /**
     * The rectangles {x0, y0, x1, y1} (ends exclusive) in screen pixels, relative to the top-left
     * corner of the crosshair's middle pixel: the arms, and the outline around them.
     */
    record Shape(List<int[]> marks, List<int[]> outline) {}

    private HitMarkerShape() {
    }

    /**
     * @param unit    screen pixels per GUI pixel (the GUI scale)
     * @param gap     GUI pixels from the middle pixel to an arm's first pixel, along the diagonal
     * @param length  pixels per arm
     * @param push    screen pixels the arms are moved outward
     * @param outline the outline's width in screen pixels, 0 for none
     */
    static Shape build(int unit, int gap, int length, int push, int outline) {
        // One arm, the one pointing down and right; the other three are its mirror images.
        int[] start = new int[length];
        for (int i = 0; i < length; i++) start[i] = (gap + i) * unit + push;

        List<int[]> arm = new ArrayList<>(length);
        for (int a : start) arm.add(new int[]{a, a, a + unit, a + unit});

        List<int[]> ring = new ArrayList<>();
        if (outline > 0) ring = outline(start, unit, outline);

        List<int[]> marks = new ArrayList<>(length * 4);
        List<int[]> rings = new ArrayList<>(ring.size() * 4);
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sy = -1; sy <= 1; sy += 2) {
                for (int[] r : arm) marks.add(mirror(r, sx, sy, unit));
                for (int[] r : ring) rings.add(mirror(r, sx, sy, unit));
            }
        }
        return new Shape(marks, rings);
    }

    /**
     * The ring around one arm: the arm's pixels each grown by {@code width} on every side, joined,
     * minus the pixels themselves. Worked out in bands of rows with the same cover, each band one
     * rectangle, or two where an arm pixel cuts it.
     */
    private static List<int[]> outline(int[] start, int unit, int width) {
        TreeSet<Integer> rows = new TreeSet<>();
        for (int a : start) {
            rows.add(a - width);
            rows.add(a);
            rows.add(a + unit);
            rows.add(a + unit + width);
        }
        List<int[]> out = new ArrayList<>();
        Integer top = null;
        for (int bottom : rows) {
            if (top != null) band(start, unit, width, top, bottom, out);
            top = bottom;
        }
        return out;
    }

    /** The ring's part in the rows from {@code top} to {@code bottom}. */
    private static void band(int[] start, int unit, int width, int top, int bottom, List<int[]> out) {
        // Every row of the band has the same cover, so its first row stands for all of them.
        int first = -1, last = -1, inside = -1;
        for (int i = 0; i < start.length; i++) {
            int a = start[i];
            if (top >= a - width && top < a + unit + width) {
                if (first < 0) first = i;
                last = i;
            }
            if (top >= a && top < a + unit) inside = i;
        }
        if (first < 0) return;
        int left = start[first] - width;
        int right = start[last] + unit + width;
        if (inside < 0) {
            out.add(new int[]{left, top, right, bottom});
            return;
        }
        int a = start[inside];
        if (left < a) out.add(new int[]{left, top, a, bottom});
        if (a + unit < right) out.add(new int[]{a + unit, top, right, bottom});
    }

    /**
     * A rectangle of the down-right arm moved into the arm pointing ({@code sx}, {@code sy}). The
     * mirror line runs through the middle of the crosshair's middle pixel, which is {@code unit}
     * wide, so x becomes {@code unit - x}.
     */
    private static int[] mirror(int[] r, int sx, int sy, int unit) {
        int x0 = sx > 0 ? r[0] : unit - r[2];
        int x1 = sx > 0 ? r[2] : unit - r[0];
        int y0 = sy > 0 ? r[1] : unit - r[3];
        int y1 = sy > 0 ? r[3] : unit - r[1];
        return new int[]{x0, y0, x1, y1};
    }
}

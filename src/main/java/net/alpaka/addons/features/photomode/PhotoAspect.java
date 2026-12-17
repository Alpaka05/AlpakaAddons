package net.alpaka.addons.features.photomode;

/**
 * The frames a photo can have. Anything but the full screen puts black bars on the preview and
 * crops the saved picture to the frame, so the file has exactly the shape the player chose.
 */
public enum PhotoAspect {
    FULL("full", "Full", 0.0),
    WIDE("16x9", "16:9", 16.0 / 9.0),
    CINEMA("235x1", "2.35:1", 2.35),
    SQUARE("1x1", "1:1", 1.0);

    /** How the frame is written in the settings file. */
    final String id;
    /** What the overlay calls it. */
    public final String label;
    /** Width over height; 0 for the whole screen, whatever its shape. */
    final double ratio;

    PhotoAspect(String id, String label, double ratio) {
        this.id = id;
        this.label = label;
        this.ratio = ratio;
    }

    /** The frame read back from the settings file; the whole screen for anything unknown. */
    static PhotoAspect byId(String id) {
        for (PhotoAspect aspect : values()) {
            if (aspect.id.equals(id)) return aspect;
        }
        return FULL;
    }

    /**
     * The frame inside a picture of this size, as {x, y, width, height} in pixels.
     *
     * The bars on either side are always the same width, down to the pixel: the frame keeps the
     * parity of the side it shrinks. That way it sits in the same place whether a texture counts its
     * rows from the top or from the bottom, and the crop of the saved picture needs no flip of its
     * own to match what the preview shows.
     */
    int[] fit(int width, int height) {
        int[] frame = new int[4];
        fit(width, height, frame);
        return frame;
    }

    /** {@link #fit(int, int)} into an array the caller keeps, for the pass that runs every frame. */
    void fit(int width, int height, int[] frame) {
        frame[0] = 0;
        frame[1] = 0;
        frame[2] = Math.max(0, width);
        frame[3] = Math.max(0, height);
        if (ratio <= 0.0 || width <= 0 || height <= 0) return;
        if (width >= height * ratio) {
            int w = sameParity((int) Math.round(height * ratio), width);
            frame[0] = (width - w) / 2;
            frame[2] = w;
        } else {
            int h = sameParity((int) Math.round(width / ratio), height);
            frame[1] = (height - h) / 2;
            frame[3] = h;
        }
    }

    /** The size, at most the whole, moved by one if needed so that whole minus size is even. */
    private static int sameParity(int size, int whole) {
        size = Math.max(1, Math.min(whole, size));
        if (((whole - size) & 1) != 0) size = size < whole ? size + 1 : size - 1;
        return Math.max(1, size);
    }
}

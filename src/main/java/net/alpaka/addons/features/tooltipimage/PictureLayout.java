package net.alpaka.addons.features.tooltipimage;

/**
 * The sizes and pixels of a picture, worked out apart from the game so they can be tested.
 *
 * A picture is drawn in GUI pixels, as the game draws its menus, and rendered at a whole number of
 * picture pixels per GUI pixel. Whole numbers keep the font and the items as sharp as in the game:
 * every texel of the 8-pixel font and of a 16-pixel item becomes the same square of pixels.
 */
final class PictureLayout {
    private PictureLayout() {}

    /** The Picture Scale setting's range. */
    static final int MIN_SCALE = 1;
    static final int MAX_SCALE = 6;
    static final int DEFAULT_SCALE = 3;

    /**
     * The longest side a picture may have, in pixels, whatever the graphics card allows: a tooltip
     * of a few hundred lines would otherwise ask for a texture of hundreds of megabytes.
     */
    static final int MAX_EDGE = 8192;

    /**
     * How far the tooltip box sprites reach past the tooltip's text on each side: 3 pixels of padding
     * and 9 of margin, which vanilla leaves transparent and a resource pack may draw a frame into.
     * The picture is drawn with all of it and cropped to what is actually there.
     */
    static final int TOOLTIP_MARGIN = 12;

    /** The chest texture's parts, in GUI pixels: the title strip, a row, the bottom edge, the inventory part. */
    static final int CHEST_TOP = 17;
    static final int CHEST_ROW = 18;
    static final int CHEST_BOTTOM_EDGE = 7;
    static final int CHEST_INVENTORY = 96;

    /** The setting as stored, put back into its range. */
    static int clampScale(int scale) {
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale));
    }

    /**
     * Picture pixels per GUI pixel for a picture of this size: the wanted scale, lowered until the
     * longer side fits in {@code maxEdge} pixels. 0 when not even one pixel per GUI pixel fits.
     */
    static int scale(int guiWidth, int guiHeight, int wanted, int maxEdge) {
        int longest = Math.max(1, Math.max(guiWidth, guiHeight));
        int fits = Math.max(0, maxEdge) / longest;
        return Math.min(clampScale(wanted), fits);
    }

    /** The GUI size of the canvas a tooltip of this text size is drawn on, margin included. */
    static int tooltipCanvas(int textSize) {
        return textSize + 2 * TOOLTIP_MARGIN;
    }

    /**
     * The height of a chest menu's picture: the title strip and the rows, then either the player's
     * inventory part of the texture or only its bottom edge, which closes the box under the rows.
     */
    static int chestHeight(int rows, boolean withInventory) {
        return CHEST_TOP + rows * CHEST_ROW + (withInventory ? CHEST_INVENTORY : CHEST_BOTTOM_EDGE);
    }

    /**
     * The smallest rectangle holding every pixel that is not fully transparent, as
     * {@code {left, top, right, bottom}} with right and bottom exclusive; null for a picture with
     * nothing in it.
     */
    static int[] contentBounds(int[] argb, int width, int height) {
        int left = width, top = height, right = -1, bottom = -1;
        for (int y = 0; y < height; y++) {
            int row = y * width;
            for (int x = 0; x < width; x++) {
                if ((argb[row + x] >>> 24) == 0) continue;
                if (x < left) left = x;
                if (x > right) right = x;
                if (y < top) top = y;
                bottom = y;
            }
        }
        return right < 0 ? null : new int[] {left, top, right + 1, bottom + 1};
    }

    /** The pixels inside {@code bounds} as a picture of their own. */
    static int[] crop(int[] argb, int width, int[] bounds) {
        int w = bounds[2] - bounds[0];
        int h = bounds[3] - bounds[1];
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            System.arraycopy(argb, (bounds[1] + y) * width + bounds[0], out, y * w, w);
        }
        return out;
    }

    /**
     * A pixel as the GUI leaves it in a target cleared to transparent black, turned into the
     * straight alpha a PNG holds.
     *
     * The GUI blends with source alpha for color and adds alpha up separately (one, one minus source
     * alpha), so a target that starts transparent ends up holding premultiplied color: a 94%-opaque
     * tooltip background is stored as its color times 0.94. Dividing by the alpha gives the color
     * back; a fully transparent pixel stays transparent black.
     */
    static int straightAlpha(int premultipliedArgb) {
        int a = premultipliedArgb >>> 24;
        if (a == 255) return premultipliedArgb;
        if (a == 0) return 0;
        int r = unpremultiply((premultipliedArgb >> 16) & 0xFF, a);
        int g = unpremultiply((premultipliedArgb >> 8) & 0xFF, a);
        int b = unpremultiply(premultipliedArgb & 0xFF, a);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int unpremultiply(int channel, int alpha) {
        return Math.min(255, (channel * 255 + alpha / 2) / alpha);
    }
}

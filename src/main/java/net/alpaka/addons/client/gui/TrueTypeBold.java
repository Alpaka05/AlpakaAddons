package net.alpaka.addons.client.gui;

import com.mojang.blaze3d.font.GlyphInfo;

/**
 * How far apart the two copies of a bold TrueType glyph are drawn.
 *
 * Minecraft has no bold faces: it draws a bold glyph twice, the second copy one GUI pixel to the
 * right. That suits the pixel font, whose strokes are one GUI pixel wide, so the copies merge into
 * a stroke twice as wide. A smooth font's strokes are much thinner than that, so the second copy
 * landed beside the first instead of on it, and bold text came out as two outlines with a gap
 * between them. Half a GUI pixel, rounded to whole texels of the font so both copies stay on the
 * screen's pixel grid where {@link GuiFont} matches the oversample to the GUI scale, makes the
 * copies overlap into one thicker stroke. A font rasterised at the GUI grid itself (oversample 1)
 * keeps vanilla's offset.
 */
public final class TrueTypeBold {
    private TrueTypeBold() {}

    /** The bold offset in GUI pixels for a font rasterised {@code oversample} times finer than the GUI grid. */
    public static float offset(float oversample) {
        if (!(oversample > 1.0f)) return 1.0f;
        int texels = Math.max(1, Math.round(oversample * 0.5f));
        return Math.min(1.0f, texels / oversample);
    }

    /** A glyph's metrics with its own bold offset; the advance of bold text grows by the same amount. */
    public record Info(float advance, float boldOffset) implements GlyphInfo {
        @Override
        public float getAdvance() {
            return this.advance;
        }

        @Override
        public float getBoldOffset() {
            return this.boldOffset;
        }
    }
}

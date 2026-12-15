package net.alpaka.addons.features.photomode;

/**
 * The color moods of Photo Mode, each a small grade on top of the player's own exposure, contrast
 * and saturation.
 *
 * A look is a color matrix in linear light (white balance, or the luminance mix of black and
 * white), a lift that tints the shadows and a gain that tints the highlights (both on the
 * displayed values), and a bit of contrast and saturation. {@link PhotoGrade} blends it in by the
 * look's strength, so every look fades smoothly into the untouched picture.
 */
public enum PhotoLook {
    NONE("none", "None",
            new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1},
            0, 0, 0, 1, 1, 1, 0.0f, 1.0f),
    /** Late afternoon sun: a lower color temperature, a touch of gold in the shadows. */
    WARM("warm", "Warm",
            new float[] {1.07f, 0, 0, 0, 1.0f, 0, 0, 0, 0.84f},
            0.012f, 0.006f, 0.0f, 1, 1, 1, 0.06f, 1.06f),
    /** Blue hour: a higher color temperature, shadows that lean blue, a little less color. */
    COOL("cool", "Cool",
            new float[] {0.90f, 0, 0, 0, 0.98f, 0, 0, 0, 1.10f},
            0.0f, 0.006f, 0.016f, 1, 1, 1, 0.05f, 0.95f),
    /**
     * Black and white with a little more red in the mix than plain luminance, as panchromatic film
     * sees it: skies come out a shade darker, and a firmer curve keeps it from looking flat.
     */
    MONO("mono", "B&W",
            new float[] {0.28f, 0.62f, 0.10f, 0.28f, 0.62f, 0.10f, 0.28f, 0.62f, 0.10f},
            0, 0, 0, 1, 1, 1, 0.22f, 1.0f),
    /**
     * A print film: the channels bleed a little into each other, blacks are lifted toward teal,
     * highlights lean warm, and the colors are a bit quieter under a gentle S-curve.
     */
    FILM("film", "Film",
            new float[] {0.92f, 0.08f, 0.0f, 0.03f, 0.92f, 0.05f, 0.0f, 0.10f, 0.90f},
            0.030f, 0.040f, 0.055f, 1.0f, 0.975f, 0.92f, 0.14f, 0.90f);

    /** How the look is written in the settings file. */
    final String id;
    /** What the overlay calls it. */
    public final String label;
    /** Row-major 3x3 matrix applied to linear color. */
    final float[] matrix;
    final float liftR, liftG, liftB;
    final float gainR, gainG, gainB;
    /** Contrast the look adds, on the same -1..1 scale as the player's own. */
    final float curve;
    /** What the look multiplies saturation by. */
    final float saturation;

    PhotoLook(String id, String label, float[] matrix, float liftR, float liftG, float liftB,
              float gainR, float gainG, float gainB, float curve, float saturation) {
        this.id = id;
        this.label = label;
        this.matrix = matrix;
        this.liftR = liftR;
        this.liftG = liftG;
        this.liftB = liftB;
        this.gainR = gainR;
        this.gainG = gainG;
        this.gainB = gainB;
        this.curve = curve;
        this.saturation = saturation;
    }

    /** The look read back from the settings file; none for anything unknown. */
    static PhotoLook byId(String id) {
        for (PhotoLook look : values()) {
            if (look.id.equals(id)) return look;
        }
        return NONE;
    }
}

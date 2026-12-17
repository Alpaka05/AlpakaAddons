package net.alpaka.addons.features.photomode;

/**
 * The numbers Photo Mode's shader works with, worked out once from the settings whenever they
 * change rather than every frame.
 *
 * The look is blended in by its strength here, on the CPU: its matrix moves toward the identity,
 * its lift toward 0, its gain toward 1, so the shader does the same few steps whatever the look
 * and strength. {@link #apply} is the shader's color math written out in Java, for the tests to
 * hold the looks to what they promise.
 */
final class PhotoGrade {
    /** Rec. 709 luminance of linear light. */
    static final float LUMA_R = 0.2126f;
    static final float LUMA_G = 0.7152f;
    static final float LUMA_B = 0.0722f;

    /** Row-major color matrix for linear light. */
    final float[] matrix = new float[9];
    /** What linear light is multiplied by first: 2 to the power of the exposure. */
    float exposure = 1.0f;
    /**
     * The white point of the highlight roll-off: the brightest value the exposure and matrix can
     * make of the game's white. It comes back down to white instead of clipping; at 1 the roll-off
     * changes nothing.
     */
    float white = 1.0f;
    float saturation = 1.0f;
    /** -1..1, the S-curve's weight: the player's contrast plus the look's. */
    float curve = 0.0f;
    final float[] lift = new float[3];
    final float[] gain = {1.0f, 1.0f, 1.0f};
    float vignette = 0.0f;
    float grain = 0.0f;
    /**
     * How shallow the depth of field is, in blocks: a pixel's blur is this times the difference of
     * the inverse distances of focus and pixel, as with a thin lens. 0 means no depth of field.
     */
    float aperture = 0.0f;
    /** The widest blur, as a share of the frame's height. */
    float blur = 0.0f;
    /** The focus distance in blocks, 0 for the middle of the frame. */
    float focus = 0.0f;

    static PhotoGrade of(PhotoSettings s) {
        PhotoGrade grade = new PhotoGrade();
        PhotoLook look = s.look;
        float t = look == PhotoLook.NONE ? 0.0f : clamp01(s.strength);
        for (int i = 0; i < 9; i++) {
            float identity = i % 4 == 0 ? 1.0f : 0.0f;
            grade.matrix[i] = identity + (look.matrix[i] - identity) * t;
        }
        grade.lift[0] = look.liftR * t;
        grade.lift[1] = look.liftG * t;
        grade.lift[2] = look.liftB * t;
        grade.gain[0] = 1.0f + (look.gainR - 1.0f) * t;
        grade.gain[1] = 1.0f + (look.gainG - 1.0f) * t;
        grade.gain[2] = 1.0f + (look.gainB - 1.0f) * t;
        grade.exposure = (float) Math.pow(2.0, s.exposure);
        grade.saturation = Math.max(0.0f, s.saturation * (1.0f + (look.saturation - 1.0f) * t));
        grade.curve = Math.max(-1.0f, Math.min(1.0f, s.contrast + look.curve * t));
        float brightestRow = 0.0f;
        for (int row = 0; row < 3; row++) {
            brightestRow = Math.max(brightestRow, grade.matrix[row * 3] + grade.matrix[row * 3 + 1] + grade.matrix[row * 3 + 2]);
        }
        grade.white = Math.max(1.0f, grade.exposure * brightestRow);
        grade.vignette = clamp01(s.vignette);
        grade.grain = clamp01(s.grain);
        float dof = clamp01(s.depthOfField);
        grade.aperture = dof > 0.0f ? 1.0f + 15.0f * dof * dof : 0.0f;
        grade.blur = dof > 0.0f ? 0.009f * (0.5f + 0.5f * dof) : 0.0f;
        grade.focus = Math.max(0.0f, s.focus);
        return grade;
    }

    /** Whether the color math leaves every color as it is. */
    boolean colorIsNeutral() {
        for (int i = 0; i < 9; i++) {
            if (matrix[i] != (i % 4 == 0 ? 1.0f : 0.0f)) return false;
        }
        return exposure == 1.0f && saturation == 1.0f && curve == 0.0f
                && lift[0] == 0.0f && lift[1] == 0.0f && lift[2] == 0.0f
                && gain[0] == 1.0f && gain[1] == 1.0f && gain[2] == 1.0f;
    }

    /** Whether there is anything for the shader to do; if not, its pass is skipped. */
    boolean changesPicture(PhotoAspect aspect) {
        return !colorIsNeutral() || aspect != PhotoAspect.FULL || vignette > 0.0f || grain > 0.0f || aperture > 0.0f;
    }

    /**
     * One displayed color (0..1 per channel) through the grade as the shader does it, without the
     * lens effects: exposure, matrix and saturation in linear light with the highlights rolled off,
     * then the S-curve and the lift and gain on the displayed value.
     */
    float[] apply(float r, float g, float b) {
        float[] lin = {linear(r) * exposure, linear(g) * exposure, linear(b) * exposure};
        float[] mixed = new float[3];
        for (int row = 0; row < 3; row++) {
            mixed[row] = matrix[row * 3] * lin[0] + matrix[row * 3 + 1] * lin[1] + matrix[row * 3 + 2] * lin[2];
        }
        float lum = LUMA_R * mixed[0] + LUMA_G * mixed[1] + LUMA_B * mixed[2];
        float[] out = new float[3];
        float[] lift = this.lift;
        for (int i = 0; i < 3; i++) {
            float v = Math.max(0.0f, lum + (mixed[i] - lum) * saturation);
            v = v * (1.0f + v / (white * white)) / (1.0f + v);
            float c = display(clamp01(v));
            c = curve(c, curve);
            c = c * gain[i] + lift[i] * (1.0f - c);
            out[i] = clamp01(c);
        }
        return out;
    }

    /** The S-curve: smoothstep toward more contrast, its inverse toward less, 0 leaves it alone. */
    static float curve(float c, float k) {
        if (k > 0.0f) return c + (c * c * (3.0f - 2.0f * c) - c) * k;
        if (k < 0.0f) return c + ((float) (0.5 - Math.sin(Math.asin(1.0 - 2.0 * c) / 3.0)) - c) * -k;
        return c;
    }

    /** The shader's stand-in for the sRGB curve: a plain 2.2 gamma, cheap and close enough. */
    static float linear(float c) {
        return (float) Math.pow(Math.max(0.0f, c), 2.2);
    }

    static float display(float c) {
        return (float) Math.pow(Math.max(0.0f, c), 1.0 / 2.2);
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }
}

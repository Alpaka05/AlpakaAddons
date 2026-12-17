package net.alpaka.addons.features.photomode;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The color math of Photo Mode's shader, through PhotoGrade.apply, its Java twin: the looks do what
 * they say, and the settings at their defaults leave the picture alone.
 */
class PhotoGradeTest {
    private static final float EPS = 2e-3f;

    private static PhotoGrade grade(PhotoLook look, float strength) {
        PhotoSettings s = new PhotoSettings();
        s.look = look;
        s.strength = strength;
        return PhotoGrade.of(s);
    }

    @Test
    void theDefaultsChangeNothing() {
        PhotoGrade grade = PhotoGrade.of(new PhotoSettings());
        assertTrue(grade.colorIsNeutral());
        assertFalse(grade.changesPicture(PhotoAspect.FULL));
        for (float r = 0.0f; r <= 1.0f; r += 0.125f) {
            for (float g = 0.0f; g <= 1.0f; g += 0.25f) {
                float[] out = grade.apply(r, g, 0.4f);
                assertEquals(r, out[0], EPS);
                assertEquals(g, out[1], EPS);
                assertEquals(0.4f, out[2], EPS);
            }
        }
    }

    @Test
    void aLookAtNoStrengthIsNoLook() {
        for (PhotoLook look : PhotoLook.values()) {
            PhotoGrade grade = grade(look, 0.0f);
            assertTrue(grade.colorIsNeutral(), look.name());
        }
    }

    @Test
    void blackAndWhiteHasNoColor() {
        PhotoGrade grade = grade(PhotoLook.MONO, 1.0f);
        float[][] colors = {{0.9f, 0.1f, 0.2f}, {0.1f, 0.8f, 0.3f}, {0.2f, 0.3f, 1.0f}, {0.5f, 0.5f, 0.5f}};
        for (float[] c : colors) {
            float[] out = grade.apply(c[0], c[1], c[2]);
            assertEquals(out[0], out[1], 1e-6f);
            assertEquals(out[1], out[2], 1e-6f);
        }
        // Red counts for more than in plain luminance, so a red reads lighter than a blue of the same strength.
        assertTrue(grade.apply(0.8f, 0.0f, 0.0f)[0] > grade.apply(0.0f, 0.0f, 0.8f)[0]);
    }

    @Test
    void warmAndCoolTintGray() {
        float[] warm = grade(PhotoLook.WARM, 1.0f).apply(0.5f, 0.5f, 0.5f);
        assertTrue(warm[0] > warm[2] + 0.03f, "warm leans red: " + warm[0] + " / " + warm[2]);
        float[] cool = grade(PhotoLook.COOL, 1.0f).apply(0.5f, 0.5f, 0.5f);
        assertTrue(cool[2] > cool[0] + 0.03f, "cool leans blue: " + cool[0] + " / " + cool[2]);
        // Half the strength, about half the tint.
        float[] half = grade(PhotoLook.WARM, 0.5f).apply(0.5f, 0.5f, 0.5f);
        assertTrue(half[0] - half[2] > 0.0f && half[0] - half[2] < warm[0] - warm[2]);
    }

    @Test
    void filmLiftsTheBlacksAndKeepsWhiteFromClipping() {
        PhotoGrade grade = grade(PhotoLook.FILM, 1.0f);
        float[] black = grade.apply(0.0f, 0.0f, 0.0f);
        assertTrue(black[0] > 0.0f && black[2] > black[0], "lifted toward teal");
        float[] white = grade.apply(1.0f, 1.0f, 1.0f);
        for (float v : white) assertTrue(v <= 1.0f && v > 0.85f);
    }

    @Test
    void exposureBrightensWithoutBlowingOut() {
        PhotoSettings s = new PhotoSettings();
        s.exposure = 1.0f;
        PhotoGrade grade = PhotoGrade.of(s);
        assertTrue(grade.apply(0.5f, 0.5f, 0.5f)[0] > 0.55f);
        // White comes back to white instead of clipping everything near it.
        assertEquals(1.0f, grade.apply(1.0f, 1.0f, 1.0f)[0], EPS);
        assertTrue(grade.apply(0.85f, 0.85f, 0.85f)[0] < 0.995f, "the highlights keep some detail");
        s.exposure = -1.0f;
        assertTrue(PhotoGrade.of(s).apply(0.5f, 0.5f, 0.5f)[0] < 0.4f);
    }

    @Test
    void contrastSpreadsOrSqueezesTheTones() {
        PhotoSettings s = new PhotoSettings();
        s.contrast = 1.0f;
        PhotoGrade more = PhotoGrade.of(s);
        assertTrue(more.apply(0.25f, 0.25f, 0.25f)[0] < 0.24f);
        assertTrue(more.apply(0.75f, 0.75f, 0.75f)[0] > 0.76f);
        assertEquals(0.5f, more.apply(0.5f, 0.5f, 0.5f)[0], EPS);
        s.contrast = -1.0f;
        PhotoGrade less = PhotoGrade.of(s);
        assertTrue(less.apply(0.25f, 0.25f, 0.25f)[0] > 0.26f);
        assertTrue(less.apply(0.75f, 0.75f, 0.75f)[0] < 0.74f);
    }

    @Test
    void theCurveKeepsItsEndsAndOrder() {
        for (float k : new float[] {-1.0f, -0.4f, 0.3f, 1.0f}) {
            assertEquals(0.0f, PhotoGrade.curve(0.0f, k), 1e-5f);
            assertEquals(0.5f, PhotoGrade.curve(0.5f, k), 1e-5f);
            assertEquals(1.0f, PhotoGrade.curve(1.0f, k), 1e-5f);
            float last = -1.0f;
            for (float c = 0.0f; c <= 1.0f; c += 0.01f) {
                float v = PhotoGrade.curve(c, k);
                assertTrue(v >= last, "rises everywhere at k=" + k);
                last = v;
            }
        }
    }

    @Test
    void saturationZeroIsGray() {
        PhotoSettings s = new PhotoSettings();
        s.saturation = 0.0f;
        float[] out = PhotoGrade.of(s).apply(0.9f, 0.2f, 0.1f);
        assertEquals(out[0], out[1], 1e-6f);
        assertEquals(out[1], out[2], 1e-6f);
        s.saturation = 2.0f;
        float[] vivid = PhotoGrade.of(s).apply(0.6f, 0.4f, 0.4f);
        assertTrue(vivid[0] - vivid[1] > 0.2f - EPS);
    }

    @Test
    void lensEffectsAndFramesNeedThePass() {
        PhotoSettings s = new PhotoSettings();
        assertTrue(PhotoGrade.of(s).changesPicture(PhotoAspect.CINEMA));
        s.vignette = 0.3f;
        assertTrue(PhotoGrade.of(s).changesPicture(PhotoAspect.FULL));
        s.vignette = 0.0f;
        s.grain = 0.2f;
        assertTrue(PhotoGrade.of(s).changesPicture(PhotoAspect.FULL));
        s.grain = 0.0f;
        s.depthOfField = 0.01f;
        PhotoGrade dof = PhotoGrade.of(s);
        assertTrue(dof.changesPicture(PhotoAspect.FULL));
        assertTrue(dof.aperture > 0.0f && dof.blur > 0.0f);
    }

    @Test
    void depthOfFieldGrowsWithTheSlider() {
        PhotoSettings s = new PhotoSettings();
        assertEquals(0.0f, PhotoGrade.of(s).aperture);
        float lastAperture = 0.0f;
        float lastBlur = 0.0f;
        for (float dof = 0.1f; dof <= 1.0f; dof += 0.1f) {
            s.depthOfField = dof;
            PhotoGrade grade = PhotoGrade.of(s);
            assertTrue(grade.aperture > lastAperture && grade.blur > lastBlur);
            lastAperture = grade.aperture;
            lastBlur = grade.blur;
        }
    }
}

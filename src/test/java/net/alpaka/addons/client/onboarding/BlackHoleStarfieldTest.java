package net.alpaka.addons.client.onboarding;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlackHoleStarfieldTest {

    @Test
    void noStarIsSeenInsideTheRing() {
        float re = 30.0f;
        for (float r = 0.0f; r < 400.0f; r += 0.5f) {
            float lensed = BlackHoleStarfield.lensedRadius(r, re);
            assertTrue(lensed >= re - 1e-3f, "r=" + r + " lensed to " + lensed);
            assertTrue(lensed >= r, "a star is pushed out, never pulled in (r=" + r + ")");
        }
        assertEquals(re, BlackHoleStarfield.lensedRadius(0.0f, re), 1e-4f);
    }

    @Test
    void farStarsBarelyMove() {
        float re = 30.0f;
        float r = 3000.0f;
        // The outer image sits about re^2 / r further out.
        assertEquals(r + re * re / r, BlackHoleStarfield.lensedRadius(r, re), 0.01f);

        float[] out = new float[2];
        BlackHoleStarfield.lens(5000.0f, 0.0f, re, 200.0f, 0.85f, out);
        assertEquals(5000.0f, out[0], 0.5f);
        assertEquals(0.0f, out[1], 0.5f);
    }

    @Test
    void withoutAHoleNothingMoves() {
        float[] out = new float[2];
        BlackHoleStarfield.lens(12.0f, -7.0f, 0.0f, 200.0f, 0.85f, out);
        assertEquals(12.0f, out[0], 1e-5f);
        assertEquals(-7.0f, out[1], 1e-5f);
    }

    @Test
    void withoutSwirlAStarMovesStraightOut() {
        float[] out = new float[2];
        BlackHoleStarfield.lens(6.0f, 8.0f, 30.0f, 500.0f, 0.0f, out);
        float r = (float) Math.hypot(out[0], out[1]);
        assertTrue(r > 10.0f);
        assertEquals(0.6f, out[0] / r, 1e-4f);
        assertEquals(0.8f, out[1] / r, 1e-4f);
    }

    @Test
    void starsBrightenTowardsTheRing() {
        float re = 30.0f;
        assertEquals(1.0f, BlackHoleStarfield.magnification(3000.0f, re), 0.01f);
        assertEquals(3.0f, BlackHoleStarfield.magnification(re, re), 1e-4f);
        assertTrue(BlackHoleStarfield.magnification(40.0f, re) > BlackHoleStarfield.magnification(80.0f, re));
        assertEquals(1.0f, BlackHoleStarfield.magnification(40.0f, 0.0f), 1e-6f);
    }
}

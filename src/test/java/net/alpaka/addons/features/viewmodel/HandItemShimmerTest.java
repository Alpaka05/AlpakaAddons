package net.alpaka.addons.features.viewmodel;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HandItemShimmerTest {

    private static final int WIDTH = 1920, HEIGHT = 1080;
    private static final Matrix4f PROJECTION = new Matrix4f().perspective((float) Math.toRadians(70.0), WIDTH / (float) HEIGHT, 0.05f, 100.0f);

    /** A plane point drawn to the frame and taken back lands where it was, however the item is turned. */
    @Test
    void takesFramePixelsBackToTheItem() {
        Matrix4f plane = new Matrix4f(PROJECTION).translate(0.5f, -0.4f, -0.9f).rotateY(-1.2f).rotateZ(0.4f).scale(1.0f / 16.0f);
        Matrix3f toItem = new Matrix3f();
        assertTrue(HandItemShimmer.invert(plane, WIDTH, HEIGHT, toItem));
        for (float x : new float[] {0.0f, 3.5f, 16.0f}) {
            for (float y : new float[] {0.0f, 8.25f, 16.0f}) {
                Vector4f clip = plane.transform(new Vector4f(x, y, 0.0f, 1.0f));
                float px = (clip.x / clip.w * 0.5f + 0.5f) * WIDTH;
                float py = (clip.y / clip.w * 0.5f + 0.5f) * HEIGHT;
                Vector3f back = toItem.transform(new Vector3f(px, py, 1.0f));
                assertEquals(x, back.x / back.z, 0.02f);
                assertEquals(y, back.y / back.z, 0.02f);
            }
        }
    }

    @Test
    void givesUpOnAPlaneSeenFromTheSide() {
        Matrix4f plane = new Matrix4f(PROJECTION).translate(0.0f, 0.0f, -1.0f).scale(1.0f, 0.0f, 1.0f);
        assertFalse(HandItemShimmer.invert(plane, WIDTH, HEIGHT, new Matrix3f()));
    }
}

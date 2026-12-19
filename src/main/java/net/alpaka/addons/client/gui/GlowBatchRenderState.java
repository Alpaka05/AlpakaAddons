package net.alpaka.addons.client.gui;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

import java.util.Arrays;

/**
 * Many round glows of {@link GlowRenderState#GLOW} as one GUI element: the same quads, the same
 * pipeline, but one entry in the GUI's layer list instead of one per glow.
 *
 * Vanilla files every element into a layer by testing its bounds against the elements already in
 * the layer, so a few thousand small elements cost millions of rectangle tests a frame. A field of
 * stars drawn as one element only pays that once.
 */
public final class GlowBatchRenderState implements GuiElementRenderState {

    /** Per glow: centre x, centre y and radius; the colors are kept apart as ints. */
    private static final int STRIDE = 3;

    private final Matrix3x2f pose;
    private final ScreenRectangle bounds;
    private float[] glows = new float[STRIDE * 64];
    private int[] colors = new int[64];
    private int count;

    /** A batch drawn under {@code pose}, inside {@code bounds} given in the pose's own coordinates. */
    public GlowBatchRenderState(Matrix3x2fc pose, int x, int y, int width, int height) {
        this.pose = new Matrix3x2f(pose);
        this.bounds = new ScreenRectangle(x, y, width, height).transformMaxBounds(pose);
    }

    /** Adds a round glow around (cx, cy), reaching out by {@code radius}. */
    public void disc(float cx, float cy, float radius, int color) {
        if (count == colors.length) {
            glows = Arrays.copyOf(glows, glows.length * 2);
            colors = Arrays.copyOf(colors, colors.length * 2);
        }
        int i = count * STRIDE;
        glows[i] = cx;
        glows[i + 1] = cy;
        glows[i + 2] = radius;
        colors[count++] = color;
    }

    public boolean isEmpty() {
        return count == 0;
    }

    @Override
    public void buildVertices(VertexConsumer consumer) {
        for (int g = 0; g < count; g++) {
            int i = g * STRIDE;
            float cx = glows[i], cy = glows[i + 1], r = glows[i + 2];
            int color = colors[g];
            float l = cx - r, rt = cx + r, t = cy - r, b = cy + r;
            // The corners and UVs of GlowRenderState.disc, in the same order.
            vertex(consumer, l, t, -1, -1, color);
            vertex(consumer, l, b, -1, 1, color);
            vertex(consumer, rt, b, 1, 1, color);
            vertex(consumer, rt, t, 1, -1, color);
        }
    }

    private void vertex(VertexConsumer consumer, float x, float y, float u, float v, int color) {
        consumer.addVertexWith2DPose(pose, x, y)
                .setColor(color)
                .setUv(u, v)
                .setUv1(0, 0)
                .setUv2(GlowRenderState.GLOW, 0)
                .setNormal(1.0f, 1.0f, 1.0f);
    }

    @Override
    public RenderPipeline pipeline() {
        return AlpakaGuiPipelines.glow();
    }

    @Override
    public TextureSetup textureSetup() {
        return TextureSetup.noTexture();
    }

    @Override
    public ScreenRectangle scissorArea() {
        return null;
    }

    @Override
    public ScreenRectangle bounds() {
        return bounds;
    }
}

package net.alpaka.addons.features.minimap;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2fc;

/**
 * A dotted line on the full map: squares of a color with a black rim, upright whichever way the line
 * goes and at whole screen pixels, like everything else drawn on it. All of a line is one element, so a
 * long route costs no more than a short one.
 *
 * @param ax    where the line starts; the dots are counted from there, so they stay where they are
 *              while the map moves
 * @param from  how far along the line, in GUI pixels, the first dot may be, and {@code to} the last
 * @param scale how many screen pixels a unit of the pose covers
 */
public record MapTrailRenderState(
        Matrix3x2fc pose, double ax, double ay, double bx, double by, double from, double to,
        int color, float scale,
        ScreenRectangle scissorArea,
        ScreenRectangle bounds
) implements GuiElementRenderState {
    private static final double STEP = 7.0;
    /** Half of a dot, with and without its rim. */
    private static final float RIM = 2.0f;
    private static final float DOT = 1.0f;
    private static final int BLACK = 0xFF000000;

    public static MapTrailRenderState of(Matrix3x2fc pose, double ax, double ay, double bx, double by, double from, double to,
                                         int color, float scale, ScreenRectangle scissor) {
        double length = Math.max(Math.hypot(bx - ax, by - ay), 1.0e-4);
        float x0 = (float) (ax + (bx - ax) * from / length);
        float y0 = (float) (ay + (by - ay) * from / length);
        float x1 = (float) (ax + (bx - ax) * to / length);
        float y1 = (float) (ay + (by - ay) * to / length);
        float reach = RIM + 1.0f;
        return new MapTrailRenderState(pose, ax, ay, bx, by, from, to, color, scale, scissor,
                IslandMapRenderState.boundsOf(Math.min(x0, x1) - reach, Math.min(y0, y1) - reach,
                        Math.max(x0, x1) + reach, Math.max(y0, y1) + reach, pose, scissor));
    }

    @Override
    public void buildVertices(VertexConsumer consumer) {
        double length = Math.max(Math.hypot(bx - ax, by - ay), 1.0e-4);
        int last = (int) Math.floor(to / STEP);
        for (int i = (int) Math.ceil(from / STEP); i <= last; i++) {
            double along = i * STEP / length;
            float x = (float) (Math.round((ax + (bx - ax) * along) * scale) / (double) scale);
            float y = (float) (Math.round((ay + (by - ay) * along) * scale) / (double) scale);
            square(consumer, x, y, RIM, BLACK);
            square(consumer, x, y, DOT, color);
        }
    }

    private void square(VertexConsumer consumer, float x, float y, float half, int tint) {
        consumer.addVertexWith2DPose(pose, x - half, y - half).setColor(tint);
        consumer.addVertexWith2DPose(pose, x - half, y + half).setColor(tint);
        consumer.addVertexWith2DPose(pose, x + half, y + half).setColor(tint);
        consumer.addVertexWith2DPose(pose, x + half, y - half).setColor(tint);
    }

    @Override
    public RenderPipeline pipeline() {
        return RenderPipelines.GUI;
    }

    @Override
    public TextureSetup textureSetup() {
        return TextureSetup.noTexture();
    }
}

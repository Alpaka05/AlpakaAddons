package net.alpaka.addons.features.minimap;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2fc;

/**
 * One part of the full map's look: the parchment, a roll, the border, the ribbon, a stamp, a label or
 * a route's dashes. {@code core/map_sheet} draws them all by their kind.
 *
 * A quad laid from the middle of one side to the middle of the opposite one, {@code halfWidth} to
 * either side of that line; for all but the dashes the line is level.
 *
 * @param kind  which part, as numbered in the shader
 * @param color what the part makes of it: a color, or how far a stamp is filled with one
 * @param scale how many screen pixels a unit of the pose covers
 */
public record MapSheetRenderState(
        Matrix3x2fc pose, int kind,
        float ax, float ay, float bx, float by, float halfWidth,
        int color, float scale,
        ScreenRectangle scissorArea,
        ScreenRectangle bounds
) implements GuiElementRenderState {
    public static final int SHEET = 0;
    public static final int ROLL = 1;
    public static final int BORDER = 2;
    public static final int RIBBON = 3;
    public static final int STAMP = 4;
    public static final int LABEL = 5;
    public static final int DASHES = 6;

    /** The rectangle from {@code x0}, {@code y0} to {@code x1}, {@code y1}. */
    public static MapSheetRenderState rect(Matrix3x2fc pose, int kind, float x0, float y0, float x1, float y1, int color,
                                           float scale, ScreenRectangle scissor) {
        float middle = (y0 + y1) / 2.0f;
        return new MapSheetRenderState(pose, kind, x0, middle, x1, middle, (y1 - y0) / 2.0f, color, scale, scissor,
                IslandMapRenderState.boundsOf(x0, y0, x1, y1, pose, scissor));
    }

    /** Dashes from one point to another, {@code halfWidth} wide to either side with the ink around them. */
    public static MapSheetRenderState dashes(Matrix3x2fc pose, float ax, float ay, float bx, float by, float halfWidth, int color,
                                             float scale, ScreenRectangle scissor) {
        return new MapSheetRenderState(pose, DASHES, ax, ay, bx, by, halfWidth, color, scale, scissor,
                IslandMapRenderState.boundsOf(Math.min(ax, bx) - halfWidth, Math.min(ay, by) - halfWidth,
                        Math.max(ax, bx) + halfWidth, Math.max(ay, by) + halfWidth, pose, scissor));
    }

    @Override
    public void buildVertices(VertexConsumer consumer) {
        float dx = bx - ax;
        float dy = by - ay;
        float length = Math.max((float) Math.sqrt(dx * dx + dy * dy), 1.0e-4f);
        float nx = -dy / length * halfWidth;
        float ny = dx / length * halfWidth;
        // UV1 is a pair of shorts.
        int lengthPx = Math.min(Math.round(length * scale), Short.MAX_VALUE);
        int widthPx = Math.min(Math.round(2.0f * halfWidth * scale), Short.MAX_VALUE);
        float halfL = lengthPx / 2.0f;
        float halfW = widthPx / 2.0f;
        corner(consumer, ax - nx, ay - ny, -halfL, -halfW, lengthPx, widthPx);
        corner(consumer, ax + nx, ay + ny, -halfL, halfW, lengthPx, widthPx);
        corner(consumer, bx + nx, by + ny, halfL, halfW, lengthPx, widthPx);
        corner(consumer, bx - nx, by - ny, halfL, -halfW, lengthPx, widthPx);
    }

    private void corner(VertexConsumer consumer, float x, float y, float localX, float localY, int lengthPx, int widthPx) {
        consumer.addVertexWith2DPose(pose, x, y)
                .setColor(color)
                .setUv(localX, localY)
                .setUv1(lengthPx, widthPx)
                .setUv2(kind, Math.round(scale))
                .setNormal(0.0f, 0.0f, 1.0f);
    }

    @Override
    public RenderPipeline pipeline() {
        return IslandMapPipelines.sheet();
    }

    @Override
    public TextureSetup textureSetup() {
        return TextureSetup.noTexture();
    }
}

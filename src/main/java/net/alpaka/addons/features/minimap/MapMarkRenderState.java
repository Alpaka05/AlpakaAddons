package net.alpaka.addons.features.minimap;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.alpaka.addons.client.gui.AlpakaGuiPipelines;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2fc;

/**
 * A line with round ends from one point to another, or a dot where both are the same: the routes
 * and waypoints on the map, and the badges of the compass letters.
 *
 * Drawn by the mod's rounded rectangle pipeline: the quad is laid along the line, and in the
 * line's own frame it is a rectangle whose corner radius is half its width, which is a capsule. The
 * shader's one-pixel falloff keeps it smooth at any angle, and the points are floats, so a mark
 * glides with the turning map instead of stepping from pixel to pixel.
 *
 * @param halfWidth     half the line's width, in the pose's units
 * @param scaleToScreen how many screen pixels one unit of the pose covers
 */
public record MapMarkRenderState(
        Matrix3x2fc pose,
        float ax, float ay, float bx, float by,
        float halfWidth,
        int color,
        float scaleToScreen,
        ScreenRectangle scissorArea,
        ScreenRectangle bounds
) implements GuiElementRenderState {

    public MapMarkRenderState(Matrix3x2fc pose, float ax, float ay, float bx, float by, float halfWidth, int color,
                              float scaleToScreen, ScreenRectangle scissorArea) {
        this(pose, ax, ay, bx, by, halfWidth, color, scaleToScreen, scissorArea, IslandMapRenderState.boundsOf(
                Math.min(ax, bx) - halfWidth, Math.min(ay, by) - halfWidth,
                Math.max(ax, bx) + halfWidth, Math.max(ay, by) + halfWidth, pose, scissorArea));
    }

    @Override
    public void buildVertices(VertexConsumer consumer) {
        float dx = bx - ax;
        float dy = by - ay;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        // Along the line, and across it; a dot has no direction and takes any.
        float ux = length > 1.0e-4f ? dx / length : 1.0f;
        float uy = length > 1.0e-4f ? dy / length : 0.0f;
        float nx = -uy;
        float ny = ux;
        float hw = halfWidth;
        int lengthPx = Math.max(1, Math.round((length + 2.0f * hw) * scaleToScreen));
        int widthPx = Math.max(1, Math.round(2.0f * hw * scaleToScreen));
        float halfL = lengthPx / 2.0f;
        float halfW = widthPx / 2.0f;
        int radiusPx = Math.round(halfW);
        // The rectangle's corners in its own frame: back-left, back-right, front-right, front-left.
        // Along and across form a rotation, so this keeps vanilla's winding whichever way the line points.
        corner(consumer, ax - ux * hw - nx * hw, ay - uy * hw - ny * hw, -halfL, -halfW, lengthPx, widthPx, radiusPx);
        corner(consumer, ax - ux * hw + nx * hw, ay - uy * hw + ny * hw, -halfL, halfW, lengthPx, widthPx, radiusPx);
        corner(consumer, bx + ux * hw + nx * hw, by + uy * hw + ny * hw, halfL, halfW, lengthPx, widthPx, radiusPx);
        corner(consumer, bx + ux * hw - nx * hw, by + uy * hw - ny * hw, halfL, -halfW, lengthPx, widthPx, radiusPx);
    }

    private void corner(VertexConsumer consumer, float x, float y, float localX, float localY,
                        int lengthPx, int widthPx, int radiusPx) {
        consumer.addVertexWith2DPose(pose, x, y)
                .setColor(color)
                .setUv(localX, localY)
                .setUv1(lengthPx, widthPx)
                .setUv2(radiusPx, 0)
                .setNormal(0.0f, 0.0f, 1.0f);
    }

    @Override
    public RenderPipeline pipeline() {
        return AlpakaGuiPipelines.roundedRect();
    }

    @Override
    public TextureSetup textureSetup() {
        return TextureSetup.noTexture();
    }
}

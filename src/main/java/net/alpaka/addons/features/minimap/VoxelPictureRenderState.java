package net.alpaka.addons.features.minimap;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2fc;

/**
 * The 3D map's picture ({@link VoxelPicture}) on the full map's paper, with an outline
 * ({@code core/map_picture}). A picture the GPU drew has its first row at the bottom, where a loaded
 * one has it at the top, so the position the shader works from is counted upwards.
 *
 * @param widthPx  the picture's size on the screen, in screen pixels
 * @param scale    how many screen pixels a GUI pixel has
 * @param fadePx   how far in from its edge the picture thins out, in screen pixels
 * @param drawn    how much of it is there yet, 0 to 1
 */
public record VoxelPictureRenderState(
        Matrix3x2fc pose,
        int x0, int y0, int x1, int y1,
        int widthPx, int heightPx, int scale, int fadePx, float drawn,
        TextureSetup textureSetup,
        ScreenRectangle scissorArea,
        ScreenRectangle bounds
) implements GuiElementRenderState {

    public VoxelPictureRenderState(Matrix3x2fc pose, int x0, int y0, int x1, int y1, int widthPx, int heightPx, int scale, int fadePx,
                                   float drawn, TextureSetup textureSetup, ScreenRectangle scissorArea) {
        this(pose, x0, y0, x1, y1, widthPx, heightPx, scale, fadePx, drawn, textureSetup, scissorArea,
                IslandMapRenderState.boundsOf(x0, y0, x1, y1, pose, scissorArea));
    }

    @Override
    public void buildVertices(VertexConsumer consumer) {
        float halfW = widthPx / 2.0f;
        float halfH = heightPx / 2.0f;
        corner(consumer, x0, y0, -halfW, halfH);
        corner(consumer, x0, y1, -halfW, -halfH);
        corner(consumer, x1, y1, halfW, -halfH);
        corner(consumer, x1, y0, halfW, halfH);
    }

    private void corner(VertexConsumer consumer, float x, float y, float localX, float localY) {
        consumer.addVertexWith2DPose(pose, x, y)
                .setColor((Math.round(drawn * 255.0f) << 24) | 0xFFFFFF)
                .setUv(localX, localY)
                .setUv1(widthPx, heightPx)
                .setUv2(scale, fadePx)
                // Fully opaque (see rounded_rect.vsh).
                .setNormal(0.0f, 0.0f, 1.0f);
    }

    @Override
    public RenderPipeline pipeline() {
        return IslandMapPipelines.picture();
    }
}

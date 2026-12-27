package net.alpaka.addons.features.minimap;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2fc;

/**
 * The island drawn from the ring texture into one quad on the screen, cut to a circle or a rounded
 * square: the minimap's face, and the full map's.
 *
 * The quad itself always stands upright; the map turns inside it. Each corner carries the block
 * position it shows (UV0, in blocks, not wrapped), so turning and sliding the map is only a matter
 * of other numbers on the four corners, and the GPU fills in every block between them. The shape is
 * cut like {@code RoundedImageRenderState}'s: the normal's x and y say which corner a vertex is
 * (-1 or 1), and with the size and corner radius in screen pixels (UV1, UV2) the fragment shader
 * works out how far a pixel is from the edge. A circle is a square whose corner radius is half its
 * side.
 *
 * @param centerX   the block position the middle of the quad shows
 * @param acrossX   the block offset from the middle to the middle of the right edge
 * @param downX     the block offset from the middle to the middle of the bottom edge
 * @param widthPx   the quad's size in screen pixels
 * @param radiusPx  its corner radius in screen pixels
 * @param fadePx    how far in from its edge it thins out, as the full map does on its paper; 0 for not at all
 * @param tint      what its colors are multiplied with; with a {@code fadePx} its alpha is how much of the
 *                  map is drawn yet
 */
public record IslandMapRenderState(
        Matrix3x2fc pose,
        float x0, float y0, float x1, float y1,
        float centerX, float centerZ,
        float acrossX, float acrossZ,
        float downX, float downZ,
        int widthPx, int heightPx, int radiusPx, int fadePx,
        int tint,
        TextureSetup textureSetup,
        ScreenRectangle scissorArea,
        ScreenRectangle bounds
) implements GuiElementRenderState {

    public IslandMapRenderState(Matrix3x2fc pose, float x0, float y0, float x1, float y1,
                                float centerX, float centerZ, float acrossX, float acrossZ, float downX, float downZ,
                                int widthPx, int heightPx, int radiusPx, int fadePx, int tint, TextureSetup textureSetup,
                                ScreenRectangle scissorArea) {
        this(pose, x0, y0, x1, y1, centerX, centerZ, acrossX, acrossZ, downX, downZ, widthPx, heightPx, radiusPx, fadePx, tint,
                textureSetup, scissorArea, boundsOf(x0, y0, x1, y1, pose, scissorArea));
    }

    static ScreenRectangle boundsOf(float x0, float y0, float x1, float y1, Matrix3x2fc pose, ScreenRectangle scissor) {
        int left = (int) Math.floor(x0);
        int top = (int) Math.floor(y0);
        ScreenRectangle rect = new ScreenRectangle(left, top, (int) Math.ceil(x1) - left, (int) Math.ceil(y1) - top)
                .transformMaxBounds(pose);
        return scissor != null ? scissor.intersection(rect) : rect;
    }

    @Override
    public void buildVertices(VertexConsumer consumer) {
        // Top-left, bottom-left, bottom-right, top-right: the order vanilla's own quads are wound in.
        vertex(consumer, x0, y0, centerX - acrossX - downX, centerZ - acrossZ - downZ, -1.0f, -1.0f);
        vertex(consumer, x0, y1, centerX - acrossX + downX, centerZ - acrossZ + downZ, -1.0f, 1.0f);
        vertex(consumer, x1, y1, centerX + acrossX + downX, centerZ + acrossZ + downZ, 1.0f, 1.0f);
        vertex(consumer, x1, y0, centerX + acrossX - downX, centerZ + acrossZ - downZ, 1.0f, -1.0f);
    }

    private void vertex(VertexConsumer consumer, float x, float y, float blockX, float blockZ, float cornerX, float cornerY) {
        consumer.addVertexWith2DPose(pose, x, y)
                .setColor(tint)
                .setUv(blockX, blockZ)
                .setUv1(widthPx, heightPx)
                .setUv2(radiusPx, fadePx)
                .setNormal(cornerX, cornerY, 1.0f);
    }

    @Override
    public RenderPipeline pipeline() {
        return IslandMapPipelines.map();
    }
}

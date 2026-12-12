package net.alpaka.addons.client.gui;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.alpaka.addons.features.chat.ChatBlurFeature;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2fc;

/**
 * One chat bubble in the GUI render state: a rounded box from (x0, y0) to (x1, y1) whose bottom
 * corner on the speaker's side is sharp and grows a tail {@code tail} units wide, to the left when
 * negative, to the right when positive, none at 0. Drawn by {@link AlpakaGuiPipelines#chatBubble()},
 * or as glass by {@link AlpakaGuiPipelines#chatBubbleGlass()} when {@code glass} is set and the
 * blurred frame covers it; otherwise the tint alone, as a blur panel falls back.
 *
 * The vertices are the rounded rectangle's ({@link RoundedRectRenderState}): UV0 the position from
 * the box's centre, UV1 the box's size and UV2 the radius, all in screen pixels, with the tail's
 * signed width in UV2's second slot, where a rectangle keeps its border. The quad reaches past the
 * box by the tail.
 */
public record ChatBubbleRenderState(
        Matrix3x2fc pose,
        int x0, int y0, int x1, int y1,
        int tail,
        int radiusPx,
        int color,
        float scaleToScreen,
        boolean glass,
        ScreenRectangle scissorArea,
        ScreenRectangle bounds
) implements GuiElementRenderState {

    public ChatBubbleRenderState(Matrix3x2fc pose, int x0, int y0, int x1, int y1, int tail, int radiusPx,
                                 int color, float scaleToScreen, boolean glass, ScreenRectangle scissorArea) {
        this(pose, x0, y0, x1, y1, tail, radiusPx, color, scaleToScreen, glass, scissorArea,
                boundsOf(x0 + Math.min(0, tail), y0, x1 + Math.max(0, tail), y1, pose, scissorArea));
    }

    private static ScreenRectangle boundsOf(int x0, int y0, int x1, int y1, Matrix3x2fc pose, ScreenRectangle scissor) {
        ScreenRectangle rect = new ScreenRectangle(x0, y0, x1 - x0, y1 - y0).transformMaxBounds(pose);
        return scissor != null ? scissor.intersection(rect) : rect;
    }

    @Override
    public void buildVertices(VertexConsumer consumer) {
        float s = this.scaleToScreen;
        float halfW = (this.x1 - this.x0) * s / 2.0f;
        float halfH = (this.y1 - this.y0) * s / 2.0f;
        int widthPx = Math.round((this.x1 - this.x0) * s);
        int heightPx = Math.round((this.y1 - this.y0) * s);
        int tailPx = Math.round(this.tail * s);
        float left = Math.min(0, this.tail);
        float right = Math.max(0, this.tail);
        float leftPx = Math.min(0, tailPx);
        float rightPx = Math.max(0, tailPx);
        vertex(consumer, this.x0 + left, this.y0, -halfW + leftPx, -halfH, widthPx, heightPx, tailPx);
        vertex(consumer, this.x0 + left, this.y1, -halfW + leftPx, halfH, widthPx, heightPx, tailPx);
        vertex(consumer, this.x1 + right, this.y1, halfW + rightPx, halfH, widthPx, heightPx, tailPx);
        vertex(consumer, this.x1 + right, this.y0, halfW + rightPx, -halfH, widthPx, heightPx, tailPx);
    }

    private void vertex(VertexConsumer consumer, float x, float y, float localX, float localY,
                        int widthPx, int heightPx, int tailPx) {
        consumer.addVertexWith2DPose(this.pose, x, y)
                .setColor(this.color)
                .setUv(localX, localY)
                .setUv1(widthPx, heightPx)
                .setUv2(this.radiusPx, tailPx)
                .setNormal(0.0f, 0.0f, 1.0f);
    }

    private boolean sampling() {
        return this.glass && ChatBlurFeature.samples(this.bounds);
    }

    @Override
    public RenderPipeline pipeline() {
        return sampling() ? AlpakaGuiPipelines.chatBubbleGlass() : AlpakaGuiPipelines.chatBubble();
    }

    @Override
    public TextureSetup textureSetup() {
        return sampling() ? ChatBlurFeature.textureSetup() : TextureSetup.noTexture();
    }
}

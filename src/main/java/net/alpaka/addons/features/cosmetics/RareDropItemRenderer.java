package net.alpaka.addons.features.cosmetics;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.alpaka.addons.client.gui.AlpakaGuiPipelines;
import net.alpaka.addons.mixin.PictureInPictureRendererAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.ARGB;
import org.joml.Quaternionf;

/**
 * Draws the rare drop animation's item in 3D, turning, onto the screen: a picture-in-picture
 * renderer, as vanilla draws the player in the inventory. The GUI's own item drawing is flat and
 * fixed, so the item is drawn here into a texture of its own each frame, at twice the screen's
 * resolution for smooth edges, and that texture goes on the screen with a white outline round the
 * item and a soft shadow under it ({@link AlpakaGuiPipelines#itemOutline()}).
 */
public final class RareDropItemRenderer extends PictureInPictureRenderer<RareDropItemRenderer.State> {

    private static final int FULL_BRIGHT = 0xF000F0;

    /** How many of the picture's pixels go into one of the screen's, each way. */
    private static final int SUPERSAMPLING = 2;

    /**
     * The item to draw, turned by {@code spin} around the upright, tipped back by {@code tilt} and
     * leant sideways by {@code roll}, all in radians, and moved {@code offsetX} GUI pixels right and
     * {@code offsetY} down from the middle of its box; {@code scale} is how big one block is, in GUI
     * pixels, and {@code alpha} how solid the item is with its outline and shadow, from 0 to 1.
     */
    public record State(ItemStackRenderState item, float spin, float tilt, float roll, float offsetX, float offsetY,
                        int x0, int y0, int x1, int y1, float scale, float alpha,
                        ScreenRectangle scissorArea, ScreenRectangle bounds) implements PictureInPictureRenderState {
        public State(ItemStackRenderState item, float spin, float tilt, float roll, float offsetX, float offsetY,
                     int x0, int y0, int x1, int y1, float scale, float alpha) {
            this(item, spin, tilt, roll, offsetX, offsetY, x0, y0, x1, y1, scale, alpha, null,
                    PictureInPictureRenderState.getBounds(x0, y0, x1, y1, null));
        }
    }

    @Override
    public Class<State> getRenderStateClass() {
        return State.class;
    }

    @Override
    public void prepare(State state, GuiRenderState guiState, FeatureRenderDispatcher dispatcher, int guiScale) {
        super.prepare(state, guiState, dispatcher, guiScale * SUPERSAMPLING);
    }

    @Override
    protected void renderToTexture(State state, PoseStack poseStack, SubmitNodeCollector collector) {
        // Moved inside the picture rather than by moving the picture, whose box can only sit on whole
        // GUI pixels: the flight and the slow bob then glide instead of stepping a pixel at a time.
        poseStack.translate(state.offsetX() / state.scale(), state.offsetY() / state.scale(), 0.0f);
        // The texture's y runs down, as the screen's does; the item's model has it up.
        poseStack.scale(1.0f, -1.0f, -1.0f);
        // The item frame's view (FIXED) faces the item away from whoever looks at it, as the frame
        // turns it round again: half a turn more shows its front, a head's face and a flat item the
        // way round it is in the inventory.
        poseStack.rotate(new Quaternionf().rotateZ(state.roll()).rotateX(state.tilt()).rotateY(state.spin() + (float) Math.PI));
        Minecraft.getInstance().gameRenderer.lighting().setupFor(
                state.item().usesBlockLight() ? Lighting.Entry.ITEMS_3D : Lighting.Entry.ITEMS_FLAT);
        state.item().submit(poseStack, collector, FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
    }

    /** Vanilla's own, but through the outline's pipeline and smoothly scaled down to the screen. */
    @Override
    protected void blitTexture(State state, GuiRenderState guiState) {
        guiState.addBlitToCurrentLayer(new BlitRenderState(AlpakaGuiPipelines.itemOutline(),
                TextureSetup.singleTexture(((PictureInPictureRendererAccessor) (Object) this).alpaka$textureView(),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)),
                state.pose(), state.x0(), state.y0(), state.x1(), state.y1(), 0.0f, 1.0f, 1.0f, 0.0f,
                ARGB.white(state.alpha()), state.scissorArea(), state.bounds()));
    }

    /** The item turns around the middle of its picture; vanilla's renderers stand theirs on the bottom edge. */
    @Override
    protected float getTranslateY(int height, int guiScale) {
        return height / 2.0f;
    }

    @Override
    protected String getTextureLabel() {
        return "alpaka rare drop item";
    }
}

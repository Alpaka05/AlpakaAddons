package net.alpaka.addons.client.gui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.Identifier;

/**
 * Render pipelines for the mod's own GUI drawing.
 *
 * {@link #roundedRect()} draws an anti-aliased rounded rectangle, filled or as a border, from a
 * single quad: the fragment shader evaluates a signed distance to the shape's edge and fades the
 * coverage over one screen pixel. That is what gives the config menu smooth curves at any GUI
 * scale, where fills could only stack one-pixel strips.
 *
 * The shape is carried in the vertex data rather than in uniforms, so any number of rectangles
 * batch into one draw like vanilla's own GUI fills. The ENTITY vertex format is borrowed for its
 * spare attributes: UV0 holds the fragment's position relative to the centre, UV1 the size and
 * UV2 the radius and border thickness - see {@link RoundedRectRenderState}.
 *
 * Registered at client start, before the shader manager compiles, so the shaders are built
 * alongside vanilla's rather than on first use ({@link AlpakaPipelines}).
 */
public final class AlpakaGuiPipelines {
    private static GuiPipeline roundedRect;
    private static GuiPipeline blurRect;
    private static GuiPipeline roundedImage;
    private static GuiPipeline chatBubble;
    private static GuiPipeline chatBubbleGlass;

    private AlpakaGuiPipelines() {}

    private static GuiPipeline glow;
    private static GuiPipeline itemOutline;

    public static void init() {
        roundedRect();
        blurRect();
        roundedImage();
        glow();
        itemOutline();
        chatBubble();
        chatBubbleGlass();
    }

    /**
     * A chat bubble: the rounded rectangle with one sharp bottom corner carrying a tail, from the
     * same vertices as {@link #roundedRect()}. See {@link ChatBubbleRenderState}.
     */
    public static GuiPipeline chatBubble() {
        if (chatBubble == null) {
            chatBubble = register(
                    AlpakaPipelines.gui()
                            .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/gui_chat_bubble"))
                            .withVertexShader(Identifier.fromNamespaceAndPath("alpaka", "core/rounded_rect"))
                            .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/chat_bubble"))
                            .withVertexBinding(0, DefaultVertexFormat.ENTITY)
                            .build());
        }
        return chatBubble;
    }

    /** The chat bubble filled with the blurred frame behind it, as {@link #blurRect()} is. */
    public static GuiPipeline chatBubbleGlass() {
        if (chatBubbleGlass == null) {
            chatBubbleGlass = register(
                    AlpakaPipelines.guiTextured()
                            .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/gui_chat_bubble_glass"))
                            .withVertexShader(Identifier.fromNamespaceAndPath("alpaka", "core/rounded_rect"))
                            .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/chat_bubble_glass"))
                            .withVertexBinding(0, DefaultVertexFormat.ENTITY)
                            .build());
        }
        return chatBubbleGlass;
    }

    /** Soft round glows, each from one quad: the onboarding's stars. See {@link GlowBatchRenderState}. */
    public static GuiPipeline glow() {
        if (glow == null) {
            glow = register(
                    AlpakaPipelines.gui()
                            .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/gui_glow"))
                            .withVertexShader(Identifier.withDefaultNamespace("core/position_tex_color"))
                            .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/gui_glow"))
                            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                            .build());
        }
        return glow;
    }

    /**
     * The rare drop animation's item with a white outline and a soft shadow, both worked out from
     * the item's picture; vanilla's own drawing of such a picture otherwise. See
     * {@code RareDropItemRenderer}.
     */
    public static GuiPipeline itemOutline() {
        if (itemOutline == null) {
            itemOutline = register(
                    AlpakaPipelines.guiTextured(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA)
                            .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/gui_item_outline"))
                            .withVertexShader(Identifier.withDefaultNamespace("core/position_tex_color"))
                            .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/item_outline"))
                            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                            .build());
        }
        return itemOutline;
    }

    /**
     * A picture with rounded corners and an optional drop shadow, from the same vertices as
     * {@link #roundedRect()}: the fragment shader samples the texture across the rectangle and
     * cuts it to the rounded shape. See {@link RoundedImageRenderState}.
     */
    public static GuiPipeline roundedImage() {
        if (roundedImage == null) {
            roundedImage = register(
                    AlpakaPipelines.guiTextured()
                            .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/gui_rounded_image"))
                            .withVertexShader(Identifier.fromNamespaceAndPath("alpaka", "core/rounded_rect"))
                            .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/rounded_image"))
                            .withVertexBinding(0, DefaultVertexFormat.ENTITY)
                            .build());
        }
        return roundedImage;
    }

    /**
     * The rounded rectangle again, filled with the blurred frame behind it: the same vertices and
     * vertex shader as {@link #roundedRect()}, on top of vanilla's textured GUI snippet so the
     * fragment shader gets a sampler for the blurred copy. See {@link BlurRectRenderState}.
     */
    public static GuiPipeline blurRect() {
        if (blurRect == null) {
            blurRect = register(
                    AlpakaPipelines.guiTextured()
                            .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/gui_blur_rect"))
                            .withVertexShader(Identifier.fromNamespaceAndPath("alpaka", "core/rounded_rect"))
                            .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/blur_rect"))
                            .withVertexBinding(0, DefaultVertexFormat.ENTITY)
                            .build());
        }
        return blurRect;
    }

    public static GuiPipeline roundedRect() {
        if (roundedRect == null) {
            roundedRect = register(
                    AlpakaPipelines.gui()
                            .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/gui_rounded_rect"))
                            .withVertexShader(Identifier.fromNamespaceAndPath("alpaka", "core/rounded_rect"))
                            .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/rounded_rect"))
                            .withVertexBinding(0, DefaultVertexFormat.ENTITY)
                            .build());
        }
        return roundedRect;
    }

    /** The GUI is drawn in a pass with a color target alone. */
    private static GuiPipeline register(RenderPipeline pipeline) {
        AlpakaPipelines.register(pipeline, RenderPassLayouts.COLOR_ONLY);
        return GuiPipeline.of(() -> pipeline);
    }
}

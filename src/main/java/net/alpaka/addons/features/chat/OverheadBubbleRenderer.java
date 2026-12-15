package net.alpaka.addons.features.chat;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.nametag.CustomNameTagFeature;
import net.alpaka.addons.mixin.RenderPipelinesAccessor;
import net.alpaka.addons.mixin.RenderTypeInvoker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the bubbles of {@link OverheadChatBubbles} over the players' heads.
 *
 * ### Where
 *
 * Over the player as the world draws them this frame: their render state gives the interpolated
 * position and where vanilla puts the name tag, and a player whose state is missing - out of view,
 * hidden, culled - gets no bubble. The newest bubble's tail points down at the head from just over
 * the name tag, a below-name line and the mod's own name tag included; older bubbles stack above it.
 *
 * Text is measured in the name tag's pixels (a 40th of a block). Close up a bubble keeps the size
 * it has at {@link #NEAR} blocks, where it is as large as a name tag, so it never fills the screen;
 * further away it gets smaller on screen, but much more slowly than the player under it, so it
 * stays readable out to the farthest distance a bubble is shown at ({@link #sizeFactor}).
 *
 * ### How
 *
 * The bubble is one quad whose fragment shader draws the rounded box, the tail and a soft shadow
 * ({@code overhead_bubble.fsh}), in the chat bubble's colors; the text is vanilla's world text over
 * it. Both are depth-tested and write no depth, like a name tag's background.
 *
 * Translucent things are drawn in their order buckets, and within a bucket all text before any
 * custom geometry. So each player's bubbles get a bucket of their own and their text the next one,
 * farthest player first: a nearer bubble then covers a farther one, text and all, as it should.
 * With "Improved Transparency" on, 26.3 sorts translucent things by depth itself and the buckets do
 * not matter.
 */
public final class OverheadBubbleRenderer {

    /** Vanilla's name tag scale: world units per text pixel. */
    static final float NAMETAG_SCALE = 0.025f;
    /** Below this distance a bubble keeps its size on screen, a name tag's at this distance. */
    static final double NEAR = 7.0;
    /**
     * Past NEAR its size on screen falls with the distance to this power: at 24 blocks it is still
     * about 60 % of its size up close, where the player under it is down to 30 %.
     */
    static final double FALLOFF = 0.4;

    static final int PAD_X = 5;
    static final int PAD_TOP = 3;
    static final int PAD_BOTTOM = 2;
    /** Corner radius, the chat bubble's. */
    static final int RADIUS = 5;
    /** How far the newest bubble's tail reaches down. */
    static final int TAIL = 4;
    /** Room between two bubbles. */
    static final int GAP = 2;
    /** Room between the name tag and the tail's tip. */
    static final int ABOVE_TAG = 2;
    /** Without a name tag, the tail's tip sits this far over the head, in blocks. */
    static final double ABOVE_HEAD = 0.3;
    /** How far the quad reaches past the bubble, for the shadow. */
    static final int MARGIN = 7;
    static final int WRAP = 160;
    static final int MAX_LINES = 5;
    /** How opaque the bubble is: a little more than the chat's, as the world behind it is busier. */
    static final float BODY_ALPHA = 0.78f;
    /** The bubble lies this far behind its text, in text pixels, as vanilla's text backgrounds do. */
    private static final float UNDER_TEXT = -0.01f;

    /** The first order bucket the bubbles use, well clear of the mod's other world text (1). */
    private static final int ORDER_BASE = 64;
    /** At most this many players' bubbles are drawn, the nearest ones. */
    private static final int MAX_DRAWN = 24;
    /** How quickly a bubble glides to its place in the stack, and the bubbles fade with the view, per second. */
    private static final float GLIDE = 14.0f;
    private static final float PRESENCE_PER_SECOND = 5.0f;

    private static RenderType renderType;
    private static long lastFrameNanos;

    /** One player's bubbles as drawn this frame. */
    private record Drawn(OverheadChatBubbles.Stack stack, AvatarRenderState state, double distanceSq) {}

    private static final List<Drawn> DRAWN = new ArrayList<>();

    private OverheadBubbleRenderer() {}

    /** Builds the pipelines up front, so they are compiled with vanilla's rather than on first use. */
    public static void init() {
        renderType();
    }

    /** The bubble's shaders and vertices, shared by its own pipeline and the three of Improved Transparency. */
    private static RenderPipeline.Builder shaders() {
        return RenderPipeline.builder()
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withVertexShader(Identifier.fromNamespaceAndPath("alpaka", "core/overhead_bubble"))
                .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/overhead_bubble"))
                .withVertexBinding(0, DefaultVertexFormat.ENTITY)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withCull(false);
    }

    static RenderType renderType() {
        if (renderType != null) return renderType;
        RenderPipeline pipeline = RenderPipelinesAccessor.alpaka$register(
                shaders()
                        .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                        .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                        .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/overhead_bubble"))
                        // Since 26.3 a pipeline draws to no target unless it names one.
                        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                        // Vanilla's depth test (its depth is reversed, near being 1), no depth writes.
                        .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                        .build());
        // With Improved Transparency on, 26.3 draws everything that blends through three pipelines
        // of its own and refuses a render type that has none. They bring their own blending and
        // depth test; the shader answers each stage's define as vanilla's do.
        OitPipelineSet oit = OitPipelineSet.builder("alpaka_overhead_bubble", shaders()).build();
        RenderPipelinesAccessor.alpaka$register(oit.depthBoundsPipeline());
        RenderPipelinesAccessor.alpaka$register(oit.transmittancePipeline());
        RenderPipelinesAccessor.alpaka$register(oit.accumulatePipeline());
        renderType = RenderTypeInvoker.alpaka$create("alpaka_overhead_bubble",
                RenderSetup.builder(pipeline).setOitPipelines(oit).sortOnUpload().createRenderSetup());
        return renderType;
    }

    /**
     * How much larger than a name tag a bubble is drawn at a distance, in blocks: shrinking with
     * the distance close up, so its size on screen holds, and growing with it further away, a
     * little less than the distance, so it shrinks on screen gently.
     */
    static float sizeFactor(double distance) {
        if (distance < NEAR) return (float) (Math.max(distance, 0.5) / NEAR);
        return (float) Math.pow(distance / NEAR, 1.0 - FALLOFF);
    }

    // ------------------------------------------------------------------------------------ layout

    /** Wraps and measures a bubble's text, again only when the font changed. */
    private static void layout(OverheadChatBubbles.Bubble bubble, Font font) {
        int generation = AlpakaStyle.fontGeneration;
        if (bubble.lines != null && bubble.layoutFont == font && bubble.layoutGeneration == generation) return;
        List<FormattedText> parts = font.getSplitter().splitLines(bubble.text, WRAP, Style.EMPTY);
        if (parts.isEmpty()) parts = List.of(FormattedText.EMPTY);
        if (parts.size() > MAX_LINES) {
            // The last line that fits ends in an ellipsis, in the style its text ends with.
            List<FormattedText> kept = new ArrayList<>(parts.subList(0, MAX_LINES));
            FormattedText last = kept.get(MAX_LINES - 1);
            String ellipsis = "…";
            FormattedText head = font.getSplitter().headByWidth(last, WRAP - font.width(ellipsis), Style.EMPTY);
            kept.set(MAX_LINES - 1, FormattedText.composite(head, FormattedText.of(ellipsis, lastStyle(head))));
            parts = kept;
        }
        List<FormattedCharSequence> lines = new ArrayList<>(parts.size());
        int[] widths = new int[parts.size()];
        int widest = 0;
        for (int i = 0; i < parts.size(); i++) {
            FormattedCharSequence line = Language.getInstance().getVisualOrder(parts.get(i));
            lines.add(line);
            // The font counts a pixel of spacing after the last letter; the box does not need it.
            widths[i] = Math.max(0, font.width(line) - 1);
            widest = Math.max(widest, widths[i]);
        }
        bubble.lines = lines;
        bubble.lineWidths = widths;
        bubble.width = widest + 2 * PAD_X;
        bubble.height = PAD_TOP + lines.size() * font.lineHeight - 1 + PAD_BOTTOM;
        bubble.layoutFont = font;
        bubble.layoutGeneration = generation;
    }

    private static Style lastStyle(FormattedText text) {
        Style[] last = {Style.EMPTY};
        text.visit((style, part) -> {
            if (!part.isEmpty()) last[0] = style;
            return java.util.Optional.empty();
        }, Style.EMPTY);
        return last[0];
    }

    // ------------------------------------------------------------------------------------ drawing

    /** Called once a frame, after the world's entities were submitted, with the states they were drawn from. */
    public static void submit(LevelRenderState level, SubmitNodeCollector out) {
        long nanos = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.0f : Math.min(0.1f, (nanos - lastFrameNanos) / 1.0e9f);
        lastFrameNanos = nanos;

        // Fade every speaker in and out with the view, drawn this frame or not.
        float step = dt * PRESENCE_PER_SECOND;
        for (OverheadChatBubbles.Stack stack : OverheadChatBubbles.stacks()) {
            stack.presence = stack.visible ? Math.min(1.0f, stack.presence + step) : Math.max(0.0f, stack.presence - step);
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden()) return;

        DRAWN.clear();
        for (EntityRenderState state : level.entityRenderStates) {
            if (!(state instanceof AvatarRenderState avatar)) continue;
            OverheadChatBubbles.Stack stack = OverheadChatBubbles.forEntity(avatar.id);
            if (stack == null || stack.presence <= 0.0f || stack.bubbles.isEmpty()) continue;
            // Only over a body that is drawn: an invisible player shows none, and nor does a spectator.
            if (avatar.isInvisibleToPlayer || avatar.isSpectator) continue;
            DRAWN.add(new Drawn(stack, avatar, avatar.distanceToCameraSq));
        }
        if (DRAWN.isEmpty()) return;
        // Farthest first, so nearer bubbles go in later buckets and over them; the nearest ones if too many.
        DRAWN.sort((a, b) -> Double.compare(b.distanceSq(), a.distanceSq()));
        int skip = Math.max(0, DRAWN.size() - MAX_DRAWN);

        long now = Util.getMillis();
        float glide = 1.0f - (float) Math.exp(-dt * GLIDE);
        CameraRenderState camera = level.cameraRenderState;
        Font font = mc.font;
        PoseStack poseStack = new PoseStack();
        for (int i = skip; i < DRAWN.size(); i++) {
            int order = ORDER_BASE + 2 * (i - skip);
            submitStack(DRAWN.get(i), camera, font, poseStack, out.order(order), out.order(order + 1), now, glide);
        }
        DRAWN.clear();
    }

    /** Where the tail's tip goes, relative to the player's feet, in blocks: just over the name tag. */
    private static Vec3 tip(AvatarRenderState state) {
        Vec3 attachment = state.nameTagAttachment;
        double x = attachment != null ? attachment.x : 0.0;
        double y = attachment != null ? attachment.y : state.boundingBoxHeight;
        double z = attachment != null ? attachment.z : 0.0;
        if (state.nameTag == null) return new Vec3(x, y + ABOVE_HEAD, z);
        // Vanilla's tag: half a block over the attachment, its background a pixel over the text,
        // a below-name line lifting it by a row and a bit.
        double top = y + 0.5 + NAMETAG_SCALE;
        double score = state.scoreText != null ? 9.0 * 1.15 * NAMETAG_SCALE : 0.0;
        if (CustomNameTagFeature.isEnabled() && CustomNameTagFeature.isLocalPlayerState(state)) {
            // The mod's own tag, moved and scaled as set, and bouncing up to three pixels.
            AlpakaConfig cfg = AlpakaConfig.instance;
            float tagScale = Math.max(0.1f, cfg.nameTagScale);
            top += cfg.nameTagHeightOffset + 3.0 * NAMETAG_SCALE * tagScale;
            score *= Math.max(1.0f, tagScale);
        }
        return new Vec3(x, top + score + ABOVE_TAG * NAMETAG_SCALE, z);
    }

    private static void submitStack(Drawn drawn, CameraRenderState camera, Font font, PoseStack poseStack,
                                    OrderedSubmitNodeCollector bubbleOut, OrderedSubmitNodeCollector textOut, long now, float glide) {
        OverheadChatBubbles.Stack stack = drawn.stack();
        AvatarRenderState state = drawn.state();
        Vec3 tip = tip(state);
        double dx = state.x + tip.x - camera.pos.x;
        double dy = state.y + tip.y - camera.pos.y;
        double dz = state.z + tip.z - camera.pos.z;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        float size = AlpakaConfig.instance.overheadChatBubblesScale;
        float unit = NAMETAG_SCALE * sizeFactor(distance) * Math.max(0.25f, Math.min(size, 4.0f));

        // Bottom up: the newest bubble sits on its tail, each older one over the one after it.
        List<OverheadChatBubbles.Bubble> bubbles = stack.bubbles;
        float target = TAIL;
        for (int i = bubbles.size() - 1; i >= 0; i--) {
            OverheadChatBubbles.Bubble bubble = bubbles.get(i);
            layout(bubble, font);
            float tail = i == bubbles.size() - 1 ? 1.0f : 0.0f;
            if (Float.isNaN(bubble.bottom)) {
                bubble.bottom = target;
                bubble.tail = tail;
            } else {
                bubble.bottom += (target - bubble.bottom) * glide;
                bubble.tail += (tail - bubble.tail) * glide;
            }
            target += bubble.height + GAP;
        }

        poseStack.pushPose();
        poseStack.translate(dx, dy, dz);
        poseStack.rotate(camera.orientation);
        poseStack.scale(unit, -unit, unit);
        for (OverheadChatBubbles.Bubble bubble : bubbles) {
            float alpha = bubble.alpha(now) * stack.presence;
            if (alpha <= 0.004f) continue;
            float scale = bubble.scale(now);
            poseStack.pushPose();
            // Text space runs downwards: up the stack is negative y.
            poseStack.translate(0.0f, -bubble.bottom, 0.0f);
            poseStack.scale(scale, scale, 1.0f);
            submitBubble(bubbleOut, poseStack, bubble, alpha);
            submitText(textOut, poseStack, bubble, font, alpha);
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    /**
     * The bubble's quad, its bottom edge's middle at the pose's origin. The vertices carry the
     * shape for the shader: UV0 the place relative to the box's centre, UV1 the box's size and UV2
     * its corner radius and tail, both in sixteenths of a text pixel.
     */
    private static void submitBubble(OrderedSubmitNodeCollector out, PoseStack poseStack, OverheadChatBubbles.Bubble bubble, float alpha) {
        float halfW = bubble.width / 2.0f;
        float h = bubble.height;
        float tail = TAIL * bubble.tail;
        float x0 = -halfW - MARGIN;
        float x1 = halfW + MARGIN;
        float y0 = -h - MARGIN;
        float y1 = tail + MARGIN;
        float centre = -h / 2.0f;
        int color = ARGB.color(Math.round(alpha * BODY_ALPHA * 255.0f), bubble.rgb);
        int sizeW = bubble.width * 16;
        int sizeH = bubble.height * 16;
        int radius = RADIUS * 16;
        int tail16 = Math.round(tail * 16.0f);
        out.submitCustomGeometry(poseStack, renderType(), (pose, buffer) -> {
            vertex(buffer, pose, x0, y0, centre, color, sizeW, sizeH, radius, tail16);
            vertex(buffer, pose, x0, y1, centre, color, sizeW, sizeH, radius, tail16);
            vertex(buffer, pose, x1, y1, centre, color, sizeW, sizeH, radius, tail16);
            vertex(buffer, pose, x1, y0, centre, color, sizeW, sizeH, radius, tail16);
        });
    }

    private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, float x, float y, float centre, int color,
                               int sizeW, int sizeH, int radius, int tail) {
        buffer.addVertex(pose, x, y, UNDER_TEXT)
                .setColor(color)
                .setUv(x, y - centre)
                .setUv1(sizeW, sizeH)
                .setUv2(radius, tail)
                .setNormal(pose, 0.0f, 0.0f, 1.0f);
    }

    /**
     * The lines, each centred, in Hypixel's colors over white. A touch short of opaque: 26.3 draws
     * opaque world text in an earlier pass than any background, which would then lie over it.
     */
    private static void submitText(OrderedSubmitNodeCollector out, PoseStack poseStack, OverheadChatBubbles.Bubble bubble,
                                   Font font, float alpha) {
        int a = Math.round(alpha * 254.0f);
        // Faint text is left out: the font treats an alpha of almost nothing as fully opaque.
        if (a < 8) return;
        int color = ARGB.color(a, 0xFFFFFF);
        float top = -bubble.height + PAD_TOP;
        for (int i = 0; i < bubble.lines.size(); i++) {
            float x = -bubble.lineWidths[i] / 2.0f;
            float y = top + i * font.lineHeight;
            out.submitText(poseStack, x, y, bubble.lines.get(i), false, Font.DisplayMode.NORMAL,
                    LightCoordsUtil.FULL_BRIGHT, color, 0, 0);
        }
    }
}

package net.alpaka.addons.features.viewmodel;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.config.Chroma;
import net.alpaka.addons.mixin.RenderPipelinesAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Draws the Enchant Glow around the first-person held item, right after the hand is drawn.
 *
 * <ol>
 *   <li><b>Mask.</b> The hand frame's outline phase, which holds the hand item's silhouette (see
 *       {@link HandItemGlowFeature}), is run into a target of the screen's size: 1 on the item, 0
 *       elsewhere.</li>
 *   <li><b>Blur.</b> The mask goes down four halvings and back up, a dual Kawase blur like the
 *       panels' ({@code blur_down}, {@code blur_up}). The way back up stops at half the screen and
 *       is the glow; the smallest level, a sixteenth of the screen and widest of all, tells where
 *       the item is near at all. Both are a few small passes.</li>
 *   <li><b>Outline.</b> For a flat item (a sword, a drill: a sprite with depth) the outline is
 *       worked out on the item's own texture, the way a resource pack would draw it into the
 *       texture: every frame pixel near the item is mapped back onto the texture's grid
 *       ({@link #itemPlane}), and the outline is the set of points within its width of an opaque
 *       texture pixel, a square around each for Pixel and a circle for Smooth. Whether a texture
 *       pixel is opaque the mask says at that pixel's center on the screen. So the outline's steps
 *       are the item's own pixels, its edges are straight lines, smoothed by how much of each
 *       frame pixel they cover, and nothing depends on how the item is turned. Anything else (a
 *       block, a head) gets its outline from the screen: Pixel grows the mask along the item's
 *       projected x axis ({@code item_glow_dist}) and then its y axis, Smooth takes the distance
 *       along each row and then the column.</li>
 *   <li><b>Composite.</b> One pass over the frame ({@code item_glow}) adds the glow, the outline
 *       over it and the runes, which are glyphs of the enchanting table's alphabet in cells that
 *       drift upward and show only where the item is near.</li>
 * </ol>
 *
 * Every pass leaves out the parts of the screen far from the item early, so a small item costs
 * little. Sizes are given for a 1080 pixel high frame and scaled with the frame, so the effect
 * looks the same on any window and on Retina screens.
 */
public final class HandItemGlowRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger("AlpakaAddons/EnchantGlow");

    /** Four halvings: the widest level is a sixteenth of the frame. */
    private static final int LEVELS = 4;
    /** Outlines wider than this many frame pixels would make the distance loops too long. */
    private static final int MAX_SEARCH = 64;
    /** {@code ItemGlowConfig}: 15 vec4. */
    private static final int CONFIG_SIZE = 15 * 16;
    /** How the outline is made; {@code Runes.w} in the shaders. */
    private static final int MODE_SCREEN_PIXEL = 0, MODE_SCREEN_SMOOTH = 1, MODE_TEXTURE_PIXEL = 2, MODE_TEXTURE_SMOOTH = 3;
    /** Targets nobody asked for in this long are let go. */
    private static final long RELEASE_AFTER_NANOS = 5_000_000_000L;
    private static final Identifier RUNES = Identifier.withDefaultNamespace("textures/font/ascii_sga.png");

    private static RenderPipeline down;
    private static RenderPipeline up;
    private static RenderPipeline dist;
    private static RenderPipeline composite;

    private static TextureTarget mask;
    private static TextureTarget distances;
    /** levels.get(i) is the mask at 1/2^(i+1) of the frame's size. */
    private static final List<TextureTarget> levels = new ArrayList<>();
    /** Targets replaced or let go this frame; closed at the next, when nothing samples them any more. */
    private static final List<TextureTarget> retired = new ArrayList<>();
    private static final Map<Float, GpuBuffer> blurConfigs = new HashMap<>();
    private static GpuBuffer config;
    private static long lastUsedNanos;
    private static boolean warned;

    private HandItemGlowRenderer() {
    }

    static void init() {
        down = blur("item_glow_down", "blur_down");
        up = blur("item_glow_up", "blur_up");
        dist = RenderPipelinesAccessor.alpaka$register(
                RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                        .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/item_glow_dist"))
                        .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                        .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "post/item_glow_dist"))
                        .withBindGroupLayout(BindGroupLayout.builder()
                                .withUniform("MaskSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("FarSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("ItemGlowConfig", UniformType.UNIFORM_BUFFER)
                                .build())
                        .withColorTargetState(ColorTargetState.DEFAULT)
                        .build());
        composite = RenderPipelinesAccessor.alpaka$register(
                RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                        .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/item_glow"))
                        .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                        .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "post/item_glow"))
                        .withBindGroupLayout(BindGroupLayout.builder()
                                .withUniform("MaskSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("DistSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("GlowSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("FarSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("RuneSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("ItemGlowConfig", UniformType.UNIFORM_BUFFER)
                                .build())
                        // Premultiplied: the outline covers what is behind it, the glow mostly
                        // and the runes only add light. The frame's alpha is left as it is.
                        .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA),
                                ColorTargetState.DEFAULT.format(), ColorTargetState.WRITE_COLOR))
                        .build());
    }

    private static RenderPipeline blur(String name, String shader) {
        return RenderPipelinesAccessor.alpaka$register(
                RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                        .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/" + name))
                        .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                        .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "post/" + shader))
                        .withBindGroupLayout(BindGroupLayout.builder()
                                .withUniform("InSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("BlurConfig", UniformType.UNIFORM_BUFFER)
                                .build())
                        .withColorTargetState(ColorTargetState.DEFAULT)
                        .build());
    }

    /**
     * Called right after the hand's frame was drawn, before that frame is closed: its outline phase
     * still holds the hand item's silhouette.
     */
    public static void afterHand(FeatureRenderDispatcher.PreparedFrame frame, Projection hudProjection) {
        for (TextureTarget target : retired) target.destroyBuffers();
        retired.clear();
        long now = System.nanoTime();
        boolean masked = HandItemGlowFeature.consumeMasked();
        HandItemGlowFeature.MaskItem item = HandItemGlowFeature.consumeMaskItem();
        if (!masked || !HandItemGlowFeature.isEnabled() || down == null) {
            if (mask != null && now - lastUsedNanos > RELEASE_AFTER_NANOS) release();
            return;
        }
        lastUsedNanos = now;
        try {
            draw(frame, Minecraft.getInstance().gameRenderer.mainRenderTarget(), item, hudProjection);
        } catch (RuntimeException e) {
            if (!warned) {
                warned = true;
                LOGGER.warn("Enchant Glow failed; the held item is drawn without it", e);
            }
        }
    }

    private static void draw(FeatureRenderDispatcher.PreparedFrame frame, RenderTarget main,
                             HandItemGlowFeature.MaskItem item, Projection hudProjection) {
        if (main.width <= 0 || main.height <= 0) return;
        ensureTargets(main.width, main.height);
        AlpakaConfig cfg = AlpakaConfig.instance;
        float scale = Math.max(0.5f, main.height / 1080.0f);
        Matrix4f toClip = item == null ? null
                : hudProjection.getMatrix(new Matrix4f()).mul(RenderSystem.getModelViewStack()).mul(item.pose());
        boolean smooth = cfg.itemGlowOutlineStyle == HandItemGlowFeature.OUTLINE_SMOOTH;
        // In the item's own pixels, sixteenths of the model whatever the texture's resolution.
        float outlineWidth = Mth.clamp(cfg.itemGlowOutlinePixels, 0.0f, 1.5f);
        Matrix3f plane = item != null && item.grid() > 0
                ? itemPlane(toClip, item.planeZ(), item.grid(), main.width, main.height) : null;
        Vector4f axes = new Vector4f();
        int mode;
        if (plane != null) {
            // A flat item: the outline is worked out on its texture's own grid.
            mode = smooth ? MODE_TEXTURE_SMOOTH : MODE_TEXTURE_PIXEL;
            outlineWidth *= item.grid() / 16.0f;
        } else {
            if (!itemAxes(toClip, main.width, main.height, axes)) {
                // No item pose to go by: the screen's own axes, an item pixel a few pixels wide.
                axes.set(3.0f * scale, 0.0f, 0.0f, 3.0f * scale);
            }
            mode = smooth ? MODE_SCREEN_SMOOTH : MODE_SCREEN_PIXEL;
            if (smooth) {
                float pixel = (float) Math.sqrt(Math.hypot(axes.x, axes.y) * Math.hypot(axes.z, axes.w));
                outlineWidth = Math.min(outlineWidth * pixel, MAX_SEARCH - 1);
            }
        }
        int search = Math.min(MAX_SEARCH, (int) Math.ceil(outlineWidth) + 1);
        float glowRadius = Mth.clamp(cfg.itemGlowSize, 0.0f, 64.0f) * scale;

        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        writeConfig(encoder, cfg, scale, outlineWidth, search, mode, axes, plane, plane == null ? 0 : item.grid());
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);

        // 1. The silhouette.
        try (RenderPass pass = encoder.createRenderPass(() -> "Alpaka item glow mask",
                mask.getColorTextureView(), Optional.of(new Vector4f(0.0f)))) {
            RenderSystem.bindDefaultUniforms(pass);
            frame.executeOutline(pass);
        }

        // 2. The blur: down to the glow's level with its spacing, further with the wide one, then
        // back up from the glow's level.
        int glowLevels = Mth.clamp(31 - Integer.numberOfLeadingZeros(Math.max(1, Math.round(glowRadius))), 1, LEVELS);
        float glowOffset = Mth.clamp(glowRadius / (1 << glowLevels), 0.5f, 2.5f);
        float farOffset = Mth.clamp(2.0f * scale, 0.5f, 3.0f);
        GpuTextureView input = mask.getColorTextureView();
        for (int i = 0; i < LEVELS; i++) {
            blurPass(encoder, down, input, levels.get(i), linear, i < glowLevels ? glowOffset : farOffset);
            input = levels.get(i).getColorTextureView();
        }
        input = levels.get(glowLevels - 1).getColorTextureView();
        for (int i = glowLevels - 2; i >= 0; i--) {
            blurPass(encoder, up, input, levels.get(i), linear, glowOffset);
            input = levels.get(i).getColorTextureView();
        }
        GpuTextureView glow = levels.getFirst().getColorTextureView();
        GpuTextureView far = levels.getLast().getColorTextureView();

        // 3. The outline's first half, for an outline taken from the screen.
        if (outlineWidth > 0.0f && plane == null) {
            try (RenderPass pass = encoder.createRenderPass(() -> "Alpaka item glow distance",
                    distances.getColorTextureView(), Optional.empty())) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(dist));
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("ItemGlowConfig", config);
                pass.setUniform("MaskSampler", mask.getColorTextureView(), nearest);
                pass.setUniform("FarSampler", far, linear);
                pass.draw(3, 1, 0, 0);
            }
        }

        // 4. Glow, outline and runes onto the frame.
        GpuTextureView runes = Minecraft.getInstance().getTextureManager().getTexture(RUNES).getTextureView();
        try (RenderPass pass = encoder.createRenderPass(() -> "Alpaka item glow",
                main.getColorTextureView(), Optional.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(composite));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("ItemGlowConfig", config);
            pass.setUniform("MaskSampler", mask.getColorTextureView(), nearest);
            pass.setUniform("DistSampler", distances.getColorTextureView(), nearest);
            pass.setUniform("GlowSampler", glow, linear);
            pass.setUniform("FarSampler", far, linear);
            pass.setUniform("RuneSampler", runes, nearest);
            pass.draw(3, 1, 0, 0);
        }
    }

    /**
     * A flat item's texture on the screen: the projective map from its texture's pixels (x right,
     * y up, {@code grid} across the model) on the plane through the middle of its depth to the
     * frame's pixels, counted from the bottom as the targets' rows are. Null when the item is seen
     * edge-on. The hand is drawn with the HUD's projection and the view rotation on the model-view
     * stack, which is still pushed while the hand's frame is open; {@code toClip} holds both.
     */
    private static Matrix3f itemPlane(Matrix4f toClip, float planeZ, int grid, int width, int height) {
        Vector4f u = toClip.getColumn(0, new Vector4f()).div(grid);
        Vector4f v = toClip.getColumn(1, new Vector4f()).div(grid);
        Vector4f o = toClip.getColumn(2, new Vector4f()).mul(planeZ).add(toClip.getColumn(3, new Vector4f()));
        // Clip space to frame pixels in homogeneous form: x' = (x + w) * width / 2, likewise y.
        Matrix3f plane = new Matrix3f(
                (u.x + u.w) * 0.5f * width, (u.y + u.w) * 0.5f * height, u.w,
                (v.x + v.w) * 0.5f * width, (v.y + v.w) * 0.5f * height, v.w,
                (o.x + o.w) * 0.5f * width, (o.y + o.w) * 0.5f * height, o.w);
        // Seen edge-on, or so close to it that a texture pixel is under a frame pixel.
        Vector2f center = project(plane, grid * 0.5f, grid * 0.5f);
        Vector2f right = project(plane, grid * 0.5f + 1.0f, grid * 0.5f).sub(center);
        Vector2f up = project(plane, grid * 0.5f, grid * 0.5f + 1.0f).sub(center);
        float area = Math.abs(right.x * up.y - right.y * up.x);
        if (!(area >= 1.0f) || o.w <= 1.0e-4f) return null;
        return plane;
    }

    private static Vector2f project(Matrix3f plane, float x, float y) {
        Vector3f p = plane.transform(new Vector3f(x, y, 1.0f));
        return new Vector2f(p.x / p.z, p.y / p.z);
    }

    /**
     * Where the item's own pixels run on the screen: the frame pixels one item pixel (a sixteenth
     * of the model) moves along the model's x and y axes at its center, as (x.x, x.y, y.x, y.y).
     * False when the pose is unknown or the item is seen edge-on.
     */
    private static boolean itemAxes(Matrix4f toClip, int width, int height, Vector4f out) {
        if (toClip == null) return false;
        Vector4f c = toClip.transform(new Vector4f(0.5f, 0.5f, 0.5f, 1.0f));
        Vector4f x = toClip.transform(new Vector4f(0.5f + 1.0f / 16.0f, 0.5f, 0.5f, 1.0f));
        Vector4f y = toClip.transform(new Vector4f(0.5f, 0.5f + 1.0f / 16.0f, 0.5f, 1.0f));
        if (c.w <= 1.0e-4f || x.w <= 1.0e-4f || y.w <= 1.0e-4f) return false;
        // Clip space to the frame's pixels, counted from the bottom as the targets' rows are.
        float cx = (c.x / c.w * 0.5f + 0.5f) * width, cy = (c.y / c.w * 0.5f + 0.5f) * height;
        out.set((x.x / x.w * 0.5f + 0.5f) * width - cx, (x.y / x.w * 0.5f + 0.5f) * height - cy,
                (y.x / y.w * 0.5f + 0.5f) * width - cx, (y.y / y.w * 0.5f + 0.5f) * height - cy);
        float area = Math.abs(out.x * out.w - out.y * out.z);
        return area >= 0.5f && Float.isFinite(area);
    }

    private static void blurPass(CommandEncoder encoder, RenderPipeline pipeline, GpuTextureView input,
                                 TextureTarget target, GpuSampler sampler, float offset) {
        try (RenderPass pass = encoder.createRenderPass(() -> "Alpaka item glow blur", target.getColorTextureView(), Optional.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("BlurConfig", blurConfig(offset));
            pass.setUniform("InSampler", input, sampler);
            pass.draw(3, 1, 0, 0);
        }
    }

    private static GpuBuffer blurConfig(float offset) {
        // In sixteenths, so the few offsets in use share their buffers.
        float key = Math.round(offset * 16.0f) / 16.0f;
        return blurConfigs.computeIfAbsent(key, value -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                return RenderSystem.getDevice().createBuffer(() -> "Alpaka item glow blur config",
                        GpuBuffer.USAGE_UNIFORM, Std140Builder.onStack(stack, 16).putFloat(value).get());
            }
        });
    }

    /** The settings as the shaders read them; see {@code ItemGlowConfig} in {@code item_glow.fsh}. */
    private static void writeConfig(CommandEncoder encoder, AlpakaConfig cfg, float scale, float outlineWidth, int search,
                                    int mode, Vector4f axes, Matrix3f plane, int grid) {
        if (config == null) {
            config = RenderSystem.getDevice().createBuffer(() -> "Alpaka item glow config",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, CONFIG_SIZE);
        }
        Matrix3f toTexture = plane == null ? new Matrix3f() : new Matrix3f(plane).invert();
        if (plane == null) plane = new Matrix3f();
        long nowMs = System.currentTimeMillis();
        // Seconds, wrapped every hour so a float keeps the animation smooth.
        float time = (System.nanoTime() % 3_600_000_000_000L) / 1.0e9f;
        float pulseSpeed = Mth.clamp(cfg.itemGlowPulseSpeed, 0.1f, 3.0f);
        float pulse = 1.0f - Mth.clamp(cfg.itemGlowPulse, 0.0f, 1.0f)
                * (0.5f - 0.5f * Mth.cos(time * pulseSpeed * Mth.TWO_PI * 0.5f));
        float glowStrength = Mth.clamp(cfg.itemGlowStrength, 0.0f, 3.0f) * alpha(cfg.itemGlowColor) * pulse;
        float runeAmount = cfg.itemGlowRunesEnabled ? Mth.clamp(cfg.itemGlowRuneAmount, 0.05f, 1.0f) : 0.0f;
        float runeTexel = Math.max(1.0f, Math.round(Mth.clamp(cfg.itemGlowRuneSize, 1.0f, 4.0f) * scale));
        // One rainbow position is a few pixels of the frame, so a rainbow spans a sensible part of the item.
        float chromaUnit = 3.0f * scale;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            encoder.writeToBuffer(config.slice(), Std140Builder.onStack(stack, CONFIG_SIZE)
                    .putVec4(rgb(cfg.itemGlowOutlineColor, 16), rgb(cfg.itemGlowOutlineColor, 8), rgb(cfg.itemGlowOutlineColor, 0),
                            alpha(cfg.itemGlowOutlineColor))
                    .putVec4(rgb(cfg.itemGlowColor, 16), rgb(cfg.itemGlowColor, 8), rgb(cfg.itemGlowColor, 0), glowStrength)
                    .putVec4(rgb(cfg.itemGlowRuneColor, 16), rgb(cfg.itemGlowRuneColor, 8), rgb(cfg.itemGlowRuneColor, 0),
                            alpha(cfg.itemGlowRuneColor))
                    .putVec4(chroma(cfg.itemGlowOutlineChroma, nowMs, chromaUnit))
                    .putVec4(chroma(cfg.itemGlowChroma, nowMs, chromaUnit))
                    .putVec4(chroma(cfg.itemGlowRuneChroma, nowMs, chromaUnit))
                    .putVec4(outlineWidth, search, Mth.clamp(cfg.itemGlowInner, 0.0f, 1.0f) * pulse, time)
                    .putVec4(runeAmount, runeTexel, Mth.clamp(cfg.itemGlowRuneSpeed, 0.25f, 3.0f),
                            mode)
                    .putVec4(axes)
                    .putVec4(row(plane, 0, grid)).putVec4(row(plane, 1, 0.0f)).putVec4(row(plane, 2, 0.0f))
                    .putVec4(row(toTexture, 0, 0.0f)).putVec4(row(toTexture, 1, 0.0f)).putVec4(row(toTexture, 2, 0.0f))
                    .get());
        }
    }

    /** A row of a 3x3 matrix as a vec4, with something else in w. */
    private static Vector4f row(Matrix3f m, int row, float w) {
        return new Vector4f(m.get(0, row), m.get(1, row), m.get(2, row), w);
    }

    private static float rgb(int argb, int shift) {
        return ((argb >>> shift) & 0xFF) / 255.0f;
    }

    private static float alpha(int argb) {
        return (argb >>> 24) / 255.0f;
    }

    /** A rainbow for the shader: on, how far it has moved, frame pixels per rainbow, saturation. */
    private static Vector4f chroma(Chroma chroma, long nowMs, float unit) {
        if (chroma == null || !chroma.enabled) return new Vector4f(0.0f);
        double shift = chroma.shift(nowMs);
        return new Vector4f(1.0f, (float) (shift - Math.floor(shift)), chroma.size() * unit, chroma.saturation01());
    }

    private static void ensureTargets(int width, int height) {
        if (mask != null && mask.width == width && mask.height == height) return;
        release();
        GpuFormat format = ColorTargetState.DEFAULT.format();
        mask = new TextureTarget("Alpaka item glow mask", width, height, format, null);
        distances = new TextureTarget("Alpaka item glow distance", width, height, format, null);
        for (int i = 1; i <= LEVELS; i++) {
            int w = Math.max(1, (width + (1 << i) - 1) >> i);
            int h = Math.max(1, (height + (1 << i) - 1) >> i);
            levels.add(new TextureTarget("Alpaka item glow 1/" + (1 << i), w, h, format, null));
        }
    }

    /** Lets the targets go; this frame's commands may still read them, so they close next frame. */
    private static void release() {
        if (mask != null) retired.add(mask);
        if (distances != null) retired.add(distances);
        retired.addAll(levels);
        levels.clear();
        mask = null;
        distances = null;
    }
}

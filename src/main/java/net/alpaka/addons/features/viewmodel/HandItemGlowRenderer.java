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
 *       {@link HandItemGlowFeature}), is run into a target of the screen's size: red is 1 on the
 *       item and its outline, green on the item alone.</li>
 *   <li><b>Glow.</b> The mask goes down about six halvings, a dual Kawase blur like the panels'
 *       ({@code blur_down}), and back up ({@code item_glow_up}), where every level keeps some of
 *       its own blur under the wider one. That is a bloom: bright at the item and fading out
 *       long and soft. All of it are a few small passes.</li>
 *   <li><b>Outline.</b> Already in the mask: {@link HandItemGlowFeature#onSubmitted} draws the
 *       item shifted by up to the outline's width in every direction, depth included, into it in
 *       red, under the item itself. So the outline is where the mask is red but not green: the
 *       silhouette of the item grown as a solid body.</li>
 *   <li><b>Composite.</b> One pass over the frame ({@code item_glow}) adds the glow, the outline
 *       over it, the shimmer ({@link HandItemShimmer}) and the runes, which are glyphs of the
 *       enchanting table's alphabet in cells that drift upward and show only where the item is
 *       near. Each hand's item has its own colors here; the mask's blue tells the two apart.</li>
 * </ol>
 *
 * Every pass leaves out the parts of the screen far from the item early, so a small item costs
 * little. Sizes are given for a 1080 pixel high frame and scaled with the frame, so the effect
 * looks the same on any window and on Retina screens.
 */
public final class HandItemGlowRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger("AlpakaAddons/EnchantGlow");

    /** The most halvings, for a frame about 2160 pixels high; one less for each halving of that. */
    private static final int LEVELS = 7;
    /** Half floats: the glow's faint far end would show steps in eight bits. */
    private static final GpuFormat LEVEL_FORMAT = GpuFormat.RGBA16_FLOAT;
    private static final int HANDS = 2;
    /** {@code ItemGlowConfig}: 11 vec4 for both hands' colors and the settings, 2 for the shimmer, then 8 more for each hand's. */
    private static final int CONFIG_SIZE = (13 + HANDS * (4 + HandItemShimmer.STARS)) * 16;
    /** Targets nobody asked for in this long are let go. */
    private static final long RELEASE_AFTER_NANOS = 5_000_000_000L;
    private static final Identifier RUNES = Identifier.withDefaultNamespace("textures/font/ascii_sga.png");

    private static RenderPipeline down;
    private static RenderPipeline up;
    private static RenderPipeline composite;

    private static TextureTarget mask;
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
        down = blur("item_glow_down", "blur_down", Optional.empty());
        up = blur("item_glow_up", "item_glow_up", Optional.of(BlendFunction.TRANSLUCENT));
        composite = RenderPipelinesAccessor.alpaka$register(
                RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                        .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/item_glow"))
                        .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                        .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "post/item_glow"))
                        .withBindGroupLayout(BindGroupLayout.builder()
                                .withUniform("MaskSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("GlowSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("RuneSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("ItemGlowConfig", UniformType.UNIFORM_BUFFER)
                                .build())
                        // Premultiplied: the outline covers what is behind it, the glow mostly
                        // and the runes only add light. The frame's alpha is left as it is.
                        .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA),
                                ColorTargetState.DEFAULT.format(), ColorTargetState.WRITE_COLOR))
                        .build());
    }

    private static RenderPipeline blur(String name, String shader, Optional<BlendFunction> blend) {
        return RenderPipelinesAccessor.alpaka$register(
                RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                        .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/" + name))
                        .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                        .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "post/" + shader))
                        .withBindGroupLayout(BindGroupLayout.builder()
                                .withUniform("InSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                .withUniform("BlurConfig", UniformType.UNIFORM_BUFFER)
                                .build())
                        .withColorTargetState(new ColorTargetState(blend, LEVEL_FORMAT, ColorTargetState.WRITE_ALL))
                        .build());
    }

    /**
     * Called right after the hand's frame was drawn, before that frame is closed: its outline phase
     * still holds the hand item's silhouette.
     */
    public static void afterHand(FeatureRenderDispatcher.PreparedFrame frame, Projection projection) {
        for (TextureTarget target : retired) target.destroyBuffers();
        retired.clear();
        long now = System.nanoTime();
        boolean masked = HandItemGlowFeature.consumeMasked();
        if (!masked || !HandItemGlowFeature.isEnabled() || down == null) {
            if (mask != null && now - lastUsedNanos > RELEASE_AFTER_NANOS) release();
            return;
        }
        lastUsedNanos = now;
        try {
            draw(frame, projection, Minecraft.getInstance().gameRenderer.mainRenderTarget());
        } catch (RuntimeException e) {
            if (!warned) {
                warned = true;
                LOGGER.warn("Enchant Glow failed; the held item is drawn without it", e);
            }
        }
    }

    private static void draw(FeatureRenderDispatcher.PreparedFrame frame, Projection projection, RenderTarget main) {
        if (main.width <= 0 || main.height <= 0) return;
        ensureTargets(main.width, main.height);
        AlpakaConfig cfg = AlpakaConfig.instance;
        float scale = Math.max(0.5f, main.height / 1080.0f);

        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        updateShimmer(cfg, projection, main.width, main.height);
        writeConfig(encoder, cfg, scale);
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);

        // 1. The silhouette.
        try (RenderPass pass = encoder.createRenderPass(() -> "Alpaka item glow mask",
                mask.getColorTextureView(), Optional.of(new Vector4f(0.0f)))) {
            RenderSystem.bindDefaultUniforms(pass);
            frame.executeOutline(pass);
        }

        // 2. The bloom: down through all levels, then back up, each level laid over the next finer one.
        int count = Mth.clamp((int) Math.round(6.0 + Math.log(scale) / Math.log(2.0)), 4, LEVELS);
        float size = Mth.clamp(cfg.itemGlowSize, 0.0f, 64.0f);
        // Without a glow the runes still read it, to stay near the item.
        float spread = size <= 0.0f ? 0.85f : size / (size + 4.0f);
        GpuTextureView input = mask.getColorTextureView();
        for (int i = 0; i < count; i++) {
            blurPass(encoder, down, input, levels.get(i), linear, 0.0f);
            input = levels.get(i).getColorTextureView();
        }
        for (int i = count - 2; i >= 0; i--) {
            blurPass(encoder, up, levels.get(i + 1).getColorTextureView(), levels.get(i), linear, spread);
        }
        GpuTextureView glow = levels.getFirst().getColorTextureView();

        // 3. Glow, outline and runes onto the frame.
        GpuTextureView runes = Minecraft.getInstance().getTextureManager().getTexture(RUNES).getTextureView();
        try (RenderPass pass = encoder.createRenderPass(() -> "Alpaka item glow",
                main.getColorTextureView(), Optional.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(composite));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("ItemGlowConfig", config);
            pass.setUniform("MaskSampler", mask.getColorTextureView(), nearest);
            pass.setUniform("GlowSampler", glow, linear);
            pass.setUniform("RuneSampler", runes, nearest);
            pass.draw(3, 1, 0, 0);
        }
    }

    private static void blurPass(CommandEncoder encoder, RenderPipeline pipeline, GpuTextureView input,
                                 TextureTarget target, GpuSampler sampler, float spread) {
        try (RenderPass pass = encoder.createRenderPass(() -> "Alpaka item glow blur", target.getColorTextureView(), Optional.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("BlurConfig", blurConfig(spread));
            pass.setUniform("InSampler", input, sampler);
            pass.draw(3, 1, 0, 0);
        }
    }

    /** One texel between the blur's samples, and the spread, which {@code blur_down} doesn't read. */
    private static GpuBuffer blurConfig(float spread) {
        // In hundredths, so the few spreads in use share their buffers.
        float key = Math.round(spread * 100.0f) / 100.0f;
        return blurConfigs.computeIfAbsent(key, value -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                return RenderSystem.getDevice().createBuffer(() -> "Alpaka item glow blur config",
                        GpuBuffer.USAGE_UNIFORM, Std140Builder.onStack(stack, 16).putFloat(1.0f).putFloat(value).get());
            }
        });
    }

    /** Where the band of light is on each hand's item; the poses were collected while the hand was submitted. */
    private static void updateShimmer(AlpakaConfig cfg, Projection projection, int width, int height) {
        if (!cfg.itemGlowShimmerEnabled) return;
        Matrix4f project = projection.getMatrix(new Matrix4f());
        Matrix4f view = new Matrix4f(RenderSystem.getModelViewStack());
        long now = System.nanoTime();
        for (int hand = 0; hand < HANDS; hand++) {
            HandItemGlowFeature.shimmer(hand).update(project, view, width, height, now,
                    shimmerWidth(cfg), Mth.clamp(cfg.itemGlowShimmerSpeed, 0.25f, 3.0f), Mth.clamp(cfg.itemGlowShimmerPause, 0.5f, 10.0f),
                    cfg.itemGlowOutlineStyle != HandItemGlowFeature.OUTLINE_SMOOTH);
        }
    }

    /** From the band's middle to where it has faded out. */
    private static float shimmerWidth(AlpakaConfig cfg) {
        return Mth.clamp(cfg.itemGlowShimmerWidth, 1.0f, 12.0f) * 0.5f + 0.5f;
    }

    /** The settings as the shaders read them; see {@code ItemGlowConfig} in {@code item_glow.fsh}. */
    private static void writeConfig(CommandEncoder encoder, AlpakaConfig cfg, float scale) {
        if (config == null) {
            config = RenderSystem.getDevice().createBuffer(() -> "Alpaka item glow config",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, CONFIG_SIZE);
        }
        long nowMs = System.currentTimeMillis();
        // Seconds, wrapped every hour so a float keeps the animation smooth.
        float time = (System.nanoTime() % 3_600_000_000_000L) / 1.0e9f;
        float pulseSpeed = Mth.clamp(cfg.itemGlowPulseSpeed, 0.1f, 3.0f);
        float pulse = 1.0f - Mth.clamp(cfg.itemGlowPulse, 0.0f, 1.0f)
                * (0.5f - 0.5f * Mth.cos(time * pulseSpeed * Mth.TWO_PI * 0.5f));
        // Size 0 is no glow at all, not the thinnest one the blur can make.
        float glowStrength = cfg.itemGlowSize <= 0.0f ? 0.0f : Mth.clamp(cfg.itemGlowIntensity, 0.0f, 3.0f) * alpha(cfg.itemGlowHaloColor) * pulse;
        float runeAmount = cfg.itemGlowRunesEnabled ? Mth.clamp(cfg.itemGlowRuneAmount, 0.05f, 1.0f) : 0.0f;
        float runeTexel = Math.max(1.0f, Math.round(Mth.clamp(cfg.itemGlowRuneSize, 1.0f, 4.0f) * scale));
        // One rainbow position is a few pixels of the frame, so a rainbow spans a sensible part of the item.
        float chromaUnit = 3.0f * scale;
        // The item's rarity replaces a color, its rainbow included.
        int[] outline = new int[HANDS], halo = new int[HANDS], runes = new int[HANDS];
        for (int hand = 0; hand < HANDS; hand++) {
            int rarity = HandItemGlowFeature.rarityColor(hand);
            int mode = rarity == 0 ? 0 : cfg.itemGlowRarity;
            halo[hand] = mode >= HandItemGlowFeature.RARITY_GLOW ? rarity : 0;
            outline[hand] = mode >= HandItemGlowFeature.RARITY_OUTLINE ? rarity : 0;
            runes[hand] = mode >= HandItemGlowFeature.RARITY_RUNES ? rarity : 0;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            Std140Builder out = Std140Builder.onStack(stack, CONFIG_SIZE);
            putColors(out, cfg.itemGlowOutlineColor, outline, alpha(cfg.itemGlowOutlineColor));
            putColors(out, cfg.itemGlowHaloColor, halo, glowStrength);
            putColors(out, cfg.itemGlowRuneColor, runes, alpha(cfg.itemGlowRuneColor));
            out.putVec4(chroma(cfg.itemGlowOutlineChroma, outline, nowMs, chromaUnit))
                    .putVec4(chroma(cfg.itemGlowChroma, halo, nowMs, chromaUnit))
                    .putVec4(chroma(cfg.itemGlowRuneChroma, runes, nowMs, chromaUnit))
                    .putVec4(cfg.itemGlowOutlineThickness > 0.0f ? 1.0f : 0.0f, Math.max(2.0f, Math.round(5.0f * scale)),
                            Mth.clamp(cfg.itemGlowInnerLight, 0.0f, 1.0f) * pulse, time)
                    .putVec4(runeAmount, runeTexel, Mth.clamp(cfg.itemGlowRuneSpeed, 0.25f, 3.0f), 0.0f);
            putShimmer(out, cfg, scale);
            encoder.writeToBuffer(config.slice(), out.get());
        }
    }

    /** One color for each hand: its item's rarity where that is not 0, else the setting. */
    private static void putColors(Std140Builder out, int color, int[] rarity, float w) {
        for (int hand = 0; hand < HANDS; hand++) {
            int c = rarity[hand] != 0 ? rarity[hand] : color;
            out.putVec4(rgb(c, 16), rgb(c, 8), rgb(c, 0), w);
        }
    }

    private static void putShimmer(Std140Builder out, AlpakaConfig cfg, float scale) {
        int color = cfg.itemGlowShimmerColor;
        boolean on = cfg.itemGlowShimmerEnabled;
        out.putVec4(rgb(color, 16), rgb(color, 8), rgb(color, 0), alpha(color));
        out.putVec4(shimmerWidth(cfg), Mth.clamp(cfg.itemGlowShimmerOnItem, 0.0f, 1.0f), Math.max(1.0f, Math.round(4.0f * scale)), 0.0f);
        for (int hand = 0; hand < HANDS; hand++) {
            HandItemShimmer shimmer = HandItemGlowFeature.shimmer(hand);
            Matrix3f m = shimmer.toItem;
            out.putVec4(m.m00, m.m01, m.m02, on && shimmer.sweeping ? 1.0f : 0.0f);
            out.putVec4(m.m10, m.m11, m.m12, shimmer.grid);
            out.putVec4(m.m20, m.m21, m.m22, 0.0f);
        }
        for (int hand = 0; hand < HANDS; hand++) {
            HandItemShimmer shimmer = HandItemGlowFeature.shimmer(hand);
            out.putVec4(shimmer.dirX, shimmer.dirY, shimmer.at, 0.0f);
        }
        for (int hand = 0; hand < HANDS; hand++) {
            for (Vector4f star : HandItemGlowFeature.shimmer(hand).stars) {
                out.putVec4(star.x, star.y, star.z, on && cfg.itemGlowShimmerStars ? star.w : 0.0f);
            }
        }
    }

    private static float rgb(int argb, int shift) {
        return ((argb >>> shift) & 0xFF) / 255.0f;
    }

    private static float alpha(int argb) {
        return (argb >>> 24) / 255.0f;
    }

    /**
     * A rainbow for the shader: the hands it is on for (1 main, 2 off, 3 both), how far it has moved,
     * frame pixels per rainbow, saturation. A hand whose item has a rarity color there gets none.
     */
    private static Vector4f chroma(Chroma chroma, int[] rarity, long nowMs, float unit) {
        if (chroma == null || !chroma.enabled) return new Vector4f(0.0f);
        float hands = (rarity[0] == 0 ? 1.0f : 0.0f) + (rarity[1] == 0 ? 2.0f : 0.0f);
        double shift = chroma.shift(nowMs);
        return new Vector4f(hands, (float) (shift - Math.floor(shift)), chroma.size() * unit, chroma.saturation01());
    }

    private static void ensureTargets(int width, int height) {
        if (mask != null && mask.width == width && mask.height == height) return;
        release();
        GpuFormat format = ColorTargetState.DEFAULT.format();
        mask = new TextureTarget("Alpaka item glow mask", width, height, format, null);
        for (int i = 1; i <= LEVELS; i++) {
            int w = Math.max(1, (width + (1 << i) - 1) >> i);
            int h = Math.max(1, (height + (1 << i) - 1) >> i);
            levels.add(new TextureTarget("Alpaka item glow 1/" + (1 << i), w, h, LEVEL_FORMAT, null));
        }
    }

    /** Lets the targets go; this frame's commands may still read them, so they close next frame. */
    private static void release() {
        if (mask != null) retired.add(mask);
        retired.addAll(levels);
        levels.clear();
        mask = null;
    }
}

package net.alpaka.addons.features.viewmodel;

import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.feature.phase.SimpleFeatureRenderPhase;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.resources.model.geometry.BakedQuad;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Enchant Glow: an outline, a soft glow and drifting enchanting runes around the first-person held
 * item, drawn in screen space around its silhouette.
 *
 * How the silhouette is found: vanilla gives every item submit an outline color, and an item with
 * one gets a third submit in the outline phase, which draws the item's shape (its texture's alpha)
 * in that color. The hand's frame never runs that phase, so the hand item is submitted with a
 * marker color here, and {@link HandItemGlowRenderer} runs the phase into a mask of its own right
 * after the hand is drawn. Everything else is built from that mask; see there.
 *
 * "Hide Enchant Glint" leaves vanilla's glint off the hand item. The hand item's submits are told
 * apart the way {@link HandItemLightingFeature} does it: the hand renderer flags its submit call,
 * and every item submit created meanwhile is remembered by identity.
 */
public final class HandItemGlowFeature {

    private HandItemGlowFeature() {
    }

    /** The outline color the hand item is submitted with: white, so the mask is 1 in red and green on the item. */
    public static final int MASK_COLOR = 0xFFFFFFFF;

    /** The modes, by {@link AlpakaConfig#itemGlowMode}. */
    public static final String[] MODE_NAMES = {"Every Item", "Enchanted Only"};
    private static final int MODE_ENCHANTED_ONLY = 1;

    /** The outline styles, by {@link AlpakaConfig#itemGlowOutlineStyle}. */
    public static final String[] OUTLINE_STYLE_NAMES = {"Pixel", "Smooth"};
    /** The color the outline's copies of the hand item are drawn into the mask in: red alone. */
    static final int RING_COLOR = 0xFFFF0000;
    static final int OUTLINE_SMOOTH = 1;
    /** The most steps across that {@link #offsets} takes, so a very fine texture stays affordable. */
    private static final int MAX_STEPS = 4;

    /** Set while the hand renderer submits the local player's first-person item. */
    private static boolean capturing = false;
    /** Whether any hand item was submitted with the marker this frame. */
    private static boolean maskedThisFrame = false;
    /** Set while a hand item is being submitted with the marker. */
    private static boolean submittingMask = false;
    /** Where that item's outline goes, drawn before every other outline phase. */
    private static SimpleFeatureRenderPhase outlinePhase = null;
    /** Before 0, where items go, and the higher ones their patterns and overlays use. */
    private static final int OUTLINE_ORDER = -1;

    /** Item submits created while {@link #capturing} was set, matched by identity. */
    private static final Set<Object> HAND_SUBMITS = Collections.newSetFromMap(new IdentityHashMap<>());

    public static boolean isEnabled() {
        return AlpakaConfig.instance.itemSizeFeatureEnabled && AlpakaConfig.instance.itemGlowEnabled;
    }

    /** Builds the pipelines up front, so they are compiled with vanilla's rather than on first use. */
    public static void init() {
        HandItemGlowRenderer.init();
    }

    /** Called right before FirstPersonHandsAndItemsRenderer hands the item state to the collector. */
    public static void beginHandItem(LivingEntity entity, ItemDisplayContext context, SubmitNodeCollector collector) {
        capturing = isEnabled() && context.firstPerson() && entity == Minecraft.getInstance().player;
        outlinePhase = capturing && collector.order(OUTLINE_ORDER) instanceof SubmitNodeCollection first ? first.outline : null;
    }

    /**
     * The outline color the first-person hand item is submitted with: the marker when it gets the
     * glow, vanilla's own otherwise.
     */
    public static int outlineColor(int vanilla, ItemStack item) {
        if (!isEnabled() || item.isEmpty()) return vanilla;
        if (AlpakaConfig.instance.itemGlowMode == MODE_ENCHANTED_ONLY && !item.hasFoil()) return vanilla;
        maskedThisFrame = true;
        submittingMask = true;
        return MASK_COLOR;
    }

    /** Called right after that submit call returns. */
    public static void endHandItem() {
        capturing = false;
        submittingMask = false;
        outlinePhase = null;
    }

    /**
     * Called for everything that goes into a render phase; acts on a hand item's silhouette, that is
     * the outline phase's copy of a part of it, an item model's quads or a special model such as a
     * head, a shield or a trident. Its outline is that silhouette drawn again a number of times, each
     * time shifted by up to the outline's width in the item's own pixels (a sixteenth of the model)
     * and in {@link #RING_COLOR}. The copies go into an outline phase that is drawn before all
     * others, so the item's parts, in white, always lie over the whole outline.
     *
     * Together the copies are the item grown as a solid body, as far in depth as across: every pixel
     * of it becomes a box that sticks out by the width on all sides (Pixel) or a rounded one
     * (Smooth). So the outline runs parallel to the item's own edges and its corners repeat the
     * item's corners, the sides seen at an angle included. Grown in its plane alone, the outline
     * would be narrower along those sides and get a kink at every step.
     */
    public static void onSubmitted(SubmitNode submit) {
        if (!submittingMask || outlinePhase == null) return;
        AlpakaConfig cfg = AlpakaConfig.instance;
        float width = Math.clamp(cfg.itemGlowOutlineThickness, 0.0f, 1.5f);
        if (width <= 0.0f) return;
        boolean smooth = cfg.itemGlowOutlineStyle == OUTLINE_SMOOTH;
        if (submit instanceof ItemFeatureRenderer.Submit item && item.outlineColor() == MASK_COLOR) {
            for (float[] offset : offsets(width, smooth, texel(item.quads()))) {
                outlinePhase.submit(new ItemFeatureRenderer.Submit(shifted(item.pose(), offset), item.displayContext(),
                        item.lightCoords(), item.overlayCoords(), RING_COLOR, item.tintLayers(), item.quads(), item.foilType()));
            }
        } else if (submit instanceof ModelFeatureRenderer.Submit<?> model && model.renderType().isOutline()) {
            for (float[] offset : offsets(width, smooth, 1.0f)) {
                outlinePhase.submit(recolored(model, shifted(model.pose(), offset)));
            }
        }
    }

    private static PoseStack.Pose shifted(PoseStack.Pose pose, float[] offset) {
        PoseStack.Pose copy = pose.copy();
        copy.translate(offset[0] / 16.0f, offset[1] / 16.0f, offset[2] / 16.0f);
        return copy;
    }

    private static <S> ModelFeatureRenderer.Submit<S> recolored(ModelFeatureRenderer.Submit<S> model, PoseStack.Pose pose) {
        return new ModelFeatureRenderer.Submit<>(model.renderType(), pose, model.model(), model.state(), model.lightCoords(),
                model.overlayCoords(), RING_COLOR, model.uvMapping(), model.sheetedDecalPose());
    }

    /**
     * Shifts, in item pixels, that together grow a body by {@code width} on every side: the surface
     * of a cube (Pixel) or of a ball (Smooth). Neighboring shifts are at most as far apart as the
     * thinnest part of the item is wide ({@code texel}), so the copies leave no gap between them;
     * for an outline of half a pixel on a 16x texture that is just the cube's eight corners. Depth
     * always steps by whole pixels, as an item is never thinner than one.
     */
    static List<float[]> offsets(float width, boolean smooth, float texel) {
        List<float[]> out = new ArrayList<>();
        if (smooth) {
            // Circles of latitude from pole to pole, with shifts about as far apart as the circles.
            int circles = 5;
            for (int i = 0; i < circles; i++) {
                double latitude = Math.PI * (i / (double) (circles - 1) - 0.5);
                float r = (float) Math.cos(latitude) * width;
                float z = (float) Math.sin(latitude) * width;
                int count = i == 0 || i == circles - 1 ? 1 : i == circles / 2 ? 16 : 12;
                for (int k = 0; k < count; k++) {
                    double a = Math.PI * 2.0 * k / count;
                    out.add(new float[] {(float) Math.cos(a) * r, (float) Math.sin(a) * r, z});
                }
            }
            return out;
        }
        int across = Math.clamp((int) Math.ceil(2.0f * width / texel - 1.0e-3f), 1, MAX_STEPS);
        int deep = Math.max(1, (int) Math.ceil(2.0f * width - 1.0e-3f));
        for (int z = 0; z <= deep; z++) {
            for (int y = 0; y <= across; y++) {
                for (int x = 0; x <= across; x++) {
                    boolean surface = x == 0 || y == 0 || z == 0 || x == across || y == across || z == deep;
                    if (!surface) continue;
                    out.add(new float[] {width * (2.0f * x / across - 1.0f), width * (2.0f * y / across - 1.0f),
                            width * (2.0f * z / deep - 1.0f)});
                }
            }
        }
        return out;
    }

    /** How wide one pixel of the item's texture is, in item pixels: 1 for 16x, ½ for 32x. */
    private static float texel(List<BakedQuad> quads) {
        if (quads.isEmpty()) return 1.0f;
        int size = quads.getFirst().materialInfo().sprite().contents().width();
        return Math.min(1.0f, 16.0f / Math.max(1, size));
    }

    /** Called for every item submit the collector creates. */
    public static void onItemSubmitted(Object itemSubmit) {
        if (capturing && AlpakaConfig.instance.itemGlowNoGlint) {
            HAND_SUBMITS.add(itemSubmit);
        }
    }

    /** Whether the special model being submitted (a trident, a shield) is a hand item to be left without its glint. */
    public static boolean hidesModelGlint() {
        return capturing && AlpakaConfig.instance.itemGlowNoGlint;
    }

    /** Whether vanilla's glint is to be left out on this submit. */
    public static boolean hidesGlint(Object itemSubmit) {
        return !HAND_SUBMITS.isEmpty() && HAND_SUBMITS.contains(itemSubmit);
    }

    /**
     * Whether a hand item was submitted with the marker since this was last asked. Asked once per
     * hand frame, so a frame without a hand item (a map, an empty hand) draws no glow.
     */
    static boolean consumeMasked() {
        boolean masked = maskedThisFrame;
        maskedThisFrame = false;
        return masked;
    }

    /** At the start of the next hand render; anything left over was drawn or never will be. */
    public static void endFrame() {
        HAND_SUBMITS.clear();
        maskedThisFrame = false;
    }
}

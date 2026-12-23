package net.alpaka.addons.features.viewmodel;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.utils.ItemRarity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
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

    /**
     * The outline color each hand's item is submitted with, main hand first: the mask is 1 in red
     * and green on the item, and in blue on the off hand's, as the two can differ in color.
     */
    private static final int[] MASK_COLORS = {0xFFFFFF00, 0xFFFFFFFF};

    /** The modes, by {@link AlpakaConfig#itemGlowMode}. */
    public static final String[] MODE_NAMES = {"Every Item", "Enchanted Only"};
    private static final int MODE_ENCHANTED_ONLY = 1;

    /** The outline styles, by {@link AlpakaConfig#itemGlowOutlineStyle}. */
    public static final String[] OUTLINE_STYLE_NAMES = {"Pixel", "Smooth"};
    /** The color the outline's copies of each hand's item are drawn into the mask in: without the green. */
    private static final int[] RING_COLORS = {0xFFFF0000, 0xFFFF00FF};
    static final int OUTLINE_SMOOTH = 1;

    /** What takes the item's rarity color, by {@link AlpakaConfig#itemGlowRarity}; each adds to the one before. */
    public static final String[] RARITY_NAMES = {"Off", "Glow", "Glow + Outline", "Everything"};
    static final int RARITY_GLOW = 1;
    static final int RARITY_OUTLINE = 2;
    static final int RARITY_RUNES = 3;
    /** The most steps across that {@link #offsets} takes, so a very fine texture stays affordable. */
    private static final int MAX_STEPS = 4;

    /** Set while the hand renderer submits the local player's first-person item. */
    private static boolean capturing = false;
    /** Whether any hand item was submitted with the marker this frame. */
    private static boolean maskedThisFrame = false;
    /** Set while a hand item is being submitted with the marker. */
    private static boolean submittingMask = false;
    /** The hand that item is in: 0 for the main hand, 1 for the off hand. */
    private static int submittingHand = 0;

    /** Per hand: the color of its item's rarity, 0 for none, and the lore that was read from. */
    private static final int[] RARITY_COLORS = new int[2];
    private static final Object[] RARITY_LORE = new Object[2];
    private static final HandItemShimmer[] SHIMMERS = {new HandItemShimmer(), new HandItemShimmer()};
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

    /** The color of the rarity of the item in a hand (0 main, 1 off) as it was last submitted, or 0. */
    static int rarityColor(int hand) {
        return RARITY_COLORS[hand];
    }

    /** For the screenshot tour: freezes the shimmer so many seconds into its sweep, below 0 lets it run. */
    public static void devShimmer(double seconds) {
        HandItemShimmer.devFreeze(seconds);
    }

    static HandItemShimmer shimmer(int hand) {
        return SHIMMERS[hand];
    }

    /**
     * The outline color the first-person hand item is submitted with: the marker when it gets the
     * glow, vanilla's own otherwise.
     */
    public static int outlineColor(int vanilla, ItemStack item, InteractionHand hand, boolean rightSide) {
        if (!isEnabled() || item.isEmpty()) return vanilla;
        if (AlpakaConfig.instance.itemGlowMode == MODE_ENCHANTED_ONLY && !item.hasFoil()) return vanilla;
        maskedThisFrame = true;
        submittingMask = true;
        submittingHand = hand == InteractionHand.OFF_HAND ? 1 : 0;
        SHIMMERS[submittingHand].begin(rightSide);
        // The lore only changes when the server sends the item anew, so it is not read every frame.
        Object lore = item.get(DataComponents.LORE);
        if (lore != RARITY_LORE[submittingHand]) {
            RARITY_LORE[submittingHand] = lore;
            RARITY_COLORS[submittingHand] = ItemRarity.color(item);
        }
        return MASK_COLORS[submittingHand];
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
     * and in {@link #RING_COLORS}. The copies go into an outline phase that is drawn before all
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
        int ring = RING_COLORS[submittingHand];
        boolean itemPart = submit instanceof ItemFeatureRenderer.Submit part && part.outlineColor() == MASK_COLORS[submittingHand];
        if (cfg.itemGlowShimmerEnabled) {
            if (itemPart) {
                ItemFeatureRenderer.Submit item = (ItemFeatureRenderer.Submit) submit;
                SHIMMERS[submittingHand].add(item, texel(item.quads()));
            } else if (submit instanceof ModelFeatureRenderer.Submit<?> model && model.renderType().isOutline()) {
                SHIMMERS[submittingHand].add(model);
            }
        }
        float width = Math.clamp(cfg.itemGlowOutlineThickness, 0.0f, 1.5f);
        if (width <= 0.0f) return;
        boolean smooth = cfg.itemGlowOutlineStyle == OUTLINE_SMOOTH;
        if (itemPart) {
            ItemFeatureRenderer.Submit item = (ItemFeatureRenderer.Submit) submit;
            for (float[] offset : offsets(width, smooth, texel(item.quads()))) {
                outlinePhase.submit(new ItemFeatureRenderer.Submit(shifted(item.pose(), offset), item.displayContext(),
                        item.lightCoords(), item.overlayCoords(), ring, item.tintLayers(), item.quads(), item.foilType()));
            }
        } else if (submit instanceof ModelFeatureRenderer.Submit<?> model && model.renderType().isOutline()) {
            for (float[] offset : offsets(width, smooth, 1.0f)) {
                outlinePhase.submit(recolored(model, shifted(model.pose(), offset), ring));
            }
        }
    }

    private static PoseStack.Pose shifted(PoseStack.Pose pose, float[] offset) {
        PoseStack.Pose copy = pose.copy();
        copy.translate(offset[0] / 16.0f, offset[1] / 16.0f, offset[2] / 16.0f);
        return copy;
    }

    private static <S> ModelFeatureRenderer.Submit<S> recolored(ModelFeatureRenderer.Submit<S> model, PoseStack.Pose pose, int color) {
        return new ModelFeatureRenderer.Submit<>(model.renderType(), pose, model.model(), model.state(), model.lightCoords(),
                model.overlayCoords(), color, model.uvMapping(), model.sheetedDecalPose());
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
        for (HandItemShimmer shimmer : SHIMMERS) shimmer.clear();
    }
}

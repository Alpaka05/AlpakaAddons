package net.alpaka.addons.features.viewmodel;

import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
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

    /** The outline color the hand item is submitted with: white, so the mask is 1 on the item. */
    public static final int MASK_COLOR = 0xFFFFFFFF;

    /** The modes, by {@link AlpakaConfig#itemGlowMode}. */
    public static final String[] MODE_NAMES = {"Every Item", "Enchanted Only"};
    private static final int MODE_ENCHANTED_ONLY = 1;

    /** The outline styles, by {@link AlpakaConfig#itemGlowOutlineStyle}. */
    public static final String[] OUTLINE_STYLE_NAMES = {"Pixel", "Smooth"};
    /** The color the outline's copies of the hand item are drawn into the mask in: half its white. */
    static final int RING_COLOR = 0xFF808080;
    static final int OUTLINE_SMOOTH = 1;

    /** Set while the hand renderer submits the local player's first-person item. */
    private static boolean capturing = false;
    /** Whether any hand item was submitted with the marker this frame. */
    private static boolean maskedThisFrame = false;
    /** Set while a hand item is being submitted with the marker. */
    private static boolean submittingMask = false;
    /** The last quads looked at by {@link #isFlat}, and whether they were. */
    private static List<BakedQuad> flatQuads = null;
    private static boolean flatResult = false;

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
    public static void beginHandItem(LivingEntity entity, ItemDisplayContext context) {
        capturing = isEnabled() && context.firstPerson() && entity == Minecraft.getInstance().player;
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
    }

    /**
     * The copies of a hand item's silhouette that make its outline in the mask, for the outline
     * phase's copy of the item that is about to be submitted; none for any other submit. Each is the
     * item shifted by up to the outline's width, in the item's own pixels (a sixteenth of the
     * model), and drawn in {@link #RING_COLOR}; the item itself is drawn over them in white. So the
     * outline is the item's real silhouette, sides and all, grown by a square of its own pixels
     * (Pixel: stair steps and square corners on the item's grid however it is turned) or by a disk
     * (Smooth: rounded corners), and its edges are drawn as sharply as the item's own.
     */
    public static List<ItemFeatureRenderer.Submit> outlineCopies(ItemFeatureRenderer.Submit item) {
        if (!submittingMask || item.outlineColor() != MASK_COLOR) return List.of();
        AlpakaConfig cfg = AlpakaConfig.instance;
        float width = Math.clamp(cfg.itemGlowOutlinePixels, 0.0f, 1.5f);
        if (width <= 0.0f) return List.of();
        List<float[]> offsets = offsets(width, cfg.itemGlowOutlineStyle == OUTLINE_SMOOTH, isFlat(item.quads()));
        List<ItemFeatureRenderer.Submit> copies = new ArrayList<>(offsets.size());
        for (float[] offset : offsets) {
            PoseStack.Pose pose = item.pose().copy();
            pose.translate(offset[0] / 16.0f, offset[1] / 16.0f, offset[2] / 16.0f);
            copies.add(new ItemFeatureRenderer.Submit(pose, item.displayContext(), item.lightCoords(),
                    item.overlayCoords(), RING_COLOR, item.tintLayers(), item.quads(), item.foilType()));
        }
        return copies;
    }

    /**
     * Shifts, in item pixels, that together grow a silhouette by {@code width}: a grid (Pixel) or
     * rings (Smooth) no more than half an item pixel apart, so not even a one pixel wide part of the
     * item leaves a gap. A flat item only needs them in its own plane; anything else (a block, a
     * head) also front and back, on a coarser grid to keep the count down.
     */
    static List<float[]> offsets(float width, boolean smooth, boolean flat) {
        int n = flat ? Math.max(1, (int) Math.ceil(width / 0.5f)) : 1;
        List<float[]> plane = new ArrayList<>();
        if (smooth) {
            for (int k = 1; k <= n; k++) {
                float r = width * k / n;
                int count = Math.max(8, 4 * (int) Math.ceil(Math.PI * r / 2.0f / 0.5f));
                for (int i = 0; i < count; i++) {
                    double a = Math.PI * 2.0 * i / count;
                    plane.add(new float[] {(float) (Math.cos(a) * r), (float) (Math.sin(a) * r), 0.0f});
                }
            }
        } else {
            for (int y = -n; y <= n; y++) {
                for (int x = -n; x <= n; x++) {
                    if (x != 0 || y != 0) plane.add(new float[] {width * x / n, width * y / n, 0.0f});
                }
            }
        }
        if (flat) return plane;
        List<float[]> all = new ArrayList<>(plane);
        for (float z : new float[] {-width, width}) {
            all.add(new float[] {0.0f, 0.0f, z});
            for (float[] p : plane) all.add(new float[] {p[0], p[1], z});
        }
        return all;
    }

    /**
     * Whether quads make a flat item, such as a sword: a sprite a sixteenth deep, with sides only
     * where its pixels end. Anything deeper (a block, a head, a 3D model) is grown in depth too.
     */
    private static boolean isFlat(List<BakedQuad> quads) {
        if (quads == flatQuads) return flatResult;
        float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (BakedQuad quad : quads) {
            for (int i = 0; i < 4; i++) {
                float z = quad.position(i).z();
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
            }
        }
        flatQuads = quads;
        flatResult = !quads.isEmpty() && maxZ - minZ <= 0.1f;
        return flatResult;
    }

    /** Called for every item submit the collector creates. */
    public static void onItemSubmitted(Object itemSubmit) {
        if (capturing && AlpakaConfig.instance.itemGlowHideGlint) {
            HAND_SUBMITS.add(itemSubmit);
        }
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

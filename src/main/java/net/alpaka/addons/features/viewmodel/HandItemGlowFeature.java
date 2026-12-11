package net.alpaka.addons.features.viewmodel;

import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import org.joml.Matrix4f;
import org.joml.Vector3fc;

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
    static final int OUTLINE_SMOOTH = 1;

    /** Set while the hand renderer submits the local player's first-person item. */
    private static boolean capturing = false;
    /** Whether any hand item was submitted with the marker this frame. */
    private static boolean maskedThisFrame = false;
    /** Set while a hand item is being submitted with the marker. */
    private static boolean submittingMask = false;
    /** The first marked hand item this frame, or null: tells the outline where the item's pixels are. */
    private static MaskItem maskItem = null;

    /** The last quads looked at by {@link #shape}, and what they turned out to be. */
    private static List<BakedQuad> shapeQuads = null;
    private static float[] shapeResult = null;

    /**
     * The first marked hand item of a frame: its pose (model space to the hand's pose space) and,
     * for a flat item such as a sword (a sprite with a sixteenth of depth), the depth of its middle
     * and how many texture pixels span the model. {@code grid} is 0 for anything else (a block, a
     * head, a 3D model), which gets its outline from the screen instead.
     */
    record MaskItem(Matrix4f pose, float planeZ, int grid) {
    }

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

    /** Called for the outline phase's copy of an item, which draws its silhouette. */
    public static void onOutlineSubmitted(ItemFeatureRenderer.Submit submit) {
        if (submittingMask && maskItem == null && submit.outlineColor() == MASK_COLOR) {
            float[] shape = shape(submit.quads());
            maskItem = new MaskItem(new Matrix4f(submit.pose().pose()), shape[0], (int) shape[1]);
        }
    }

    /**
     * Whether quads make a flat item, and its grid: {middle depth, texture pixels across the model}
     * with 0 pixels for anything that isn't flat. A flat item's edges are faces one texture pixel
     * long, so the shortest of them gives the texture's resolution (16 for vanilla, 32 for many packs).
     */
    private static float[] shape(List<BakedQuad> quads) {
        if (quads == shapeQuads && shapeResult != null) return shapeResult;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        float edge = Float.MAX_VALUE;
        for (BakedQuad quad : quads) {
            float qMinX = Float.MAX_VALUE, qMaxX = -Float.MAX_VALUE, qMinY = Float.MAX_VALUE, qMaxY = -Float.MAX_VALUE;
            for (int i = 0; i < 4; i++) {
                Vector3fc p = quad.position(i);
                minX = Math.min(minX, p.x()); maxX = Math.max(maxX, p.x());
                minY = Math.min(minY, p.y()); maxY = Math.max(maxY, p.y());
                minZ = Math.min(minZ, p.z()); maxZ = Math.max(maxZ, p.z());
                qMinX = Math.min(qMinX, p.x()); qMaxX = Math.max(qMaxX, p.x());
                qMinY = Math.min(qMinY, p.y()); qMaxY = Math.max(qMaxY, p.y());
            }
            float length = switch (quad.direction()) {
                case UP, DOWN -> qMaxX - qMinX;
                case EAST, WEST -> qMaxY - qMinY;
                default -> Float.MAX_VALUE;
            };
            if (length > 1.0e-4f) edge = Math.min(edge, length);
        }
        boolean flat = !quads.isEmpty() && maxZ - minZ <= 0.1f
                && minX >= -0.01f && maxX <= 1.01f && minY >= -0.01f && maxY <= 1.01f;
        int grid = 0;
        if (flat) {
            grid = edge == Float.MAX_VALUE ? 16 : Math.clamp(Math.round(1.0f / edge), 8, 256);
        }
        shapeQuads = quads;
        shapeResult = new float[] {flat ? (minZ + maxZ) * 0.5f : 0.5f, grid};
        return shapeResult;
    }

    /** The item noted by {@link #onOutlineSubmitted} this frame, or null; cleared by asking. */
    static MaskItem consumeMaskItem() {
        MaskItem item = maskItem;
        maskItem = null;
        return item;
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
        maskItem = null;
    }
}

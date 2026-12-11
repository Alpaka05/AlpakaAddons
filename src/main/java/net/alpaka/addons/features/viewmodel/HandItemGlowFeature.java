package net.alpaka.addons.features.viewmodel;

import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import org.joml.Matrix4f;

import java.util.Collections;
import java.util.IdentityHashMap;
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
    /**
     * The pose of the first marked hand item this frame, model space to the hand's pose space, or
     * null. Tells the outline which way the item's own pixels run on the screen.
     */
    private static Matrix4f maskPose = null;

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
        if (submittingMask && maskPose == null && submit.outlineColor() == MASK_COLOR) {
            maskPose = new Matrix4f(submit.pose().pose());
        }
    }

    /** The pose noted by {@link #onOutlineSubmitted} this frame, or null; cleared by asking. */
    static Matrix4f consumeMaskPose() {
        Matrix4f pose = maskPose;
        maskPose = null;
        return pose;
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
        maskPose = null;
    }
}

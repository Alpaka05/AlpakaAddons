package net.alpaka.addons.features.viewmodel;

import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;

/**
 * Adjusting the viewmodel with the mouse, in the config menu's setup mode: the item is dragged
 * across the screen, turned, and resized with the wheel, as an alternative to the sliders. The
 * values are the sliders' own, so both stay in step and keep the sliders' ranges.
 */
public final class ViewmodelMouse {
    private ViewmodelMouse() {
    }

    /** Vanilla draws the hand with a fixed 70° field of view, whatever the FOV setting is. */
    private static final double HAND_FOV_DEG = 70.0;
    /** How far in front of the camera vanilla holds the item. */
    private static final double HAND_DEPTH = 0.72;
    private static final float TURN_DEG_PER_PIXEL = 0.6f;
    private static final float SCALE_STEP = 1.06f;
    private static final float DEPTH_STEP = 0.05f;

    private static final float OFFSET_MIN = -1.5f;
    private static final float OFFSET_MAX = 1.5f;
    private static final float SCALE_MIN = 0.2f;
    private static final float SCALE_MAX = 2.5f;

    /** Whether there is anything to adjust: the offsets only apply with Viewmodel Modifiers on. */
    public static boolean available() {
        return AlpakaConfig.instance.itemSizeFeatureEnabled;
    }

    /**
     * Moves the hand by a mouse movement in GUI pixels, so that it follows the pointer: one pixel
     * is as far as the item, at the depth it is held, moves across one pixel of the screen.
     */
    public static void move(double dx, double dy, int screenHeight) {
        AlpakaConfig config = AlpakaConfig.instance;
        double depth = Math.max(0.25, HAND_DEPTH - config.itemZOffset);
        double perPixel = 2.0 * Math.tan(Math.toRadians(HAND_FOV_DEG / 2.0)) * depth / Math.max(1, screenHeight);
        // The renderer mirrors the left arm's X offset, so right on screen is the other sign there.
        float side = rightArm() ? 1.0f : -1.0f;
        config.itemXOffset = clamp(config.itemXOffset + (float) (dx * perPixel) * side, OFFSET_MIN, OFFSET_MAX);
        config.itemYOffset = clamp(config.itemYOffset - (float) (dy * perPixel), OFFSET_MIN, OFFSET_MAX);
        AlpakaConfig.save();
    }

    /**
     * Turns the item as if its near side were grabbed: sideways turns it about the vertical
     * (yaw), up and down tilts it (pitch). With {@code roll}, sideways rolls it instead.
     */
    public static void turn(double dx, double dy, boolean roll) {
        AlpakaConfig config = AlpakaConfig.instance;
        // Yaw and roll are mirrored for the left arm by the renderer, pitch is not.
        float side = rightArm() ? 1.0f : -1.0f;
        if (roll) {
            config.itemRotationZ = Mth.wrapDegrees(config.itemRotationZ - (float) dx * TURN_DEG_PER_PIXEL * side);
        } else {
            config.itemRotationY = Mth.wrapDegrees(config.itemRotationY + (float) dx * TURN_DEG_PER_PIXEL * side);
            config.itemRotationX = Mth.wrapDegrees(config.itemRotationX + (float) dy * TURN_DEG_PER_PIXEL);
        }
        AlpakaConfig.save();
    }

    /** The wheel: up makes the item bigger, or with {@code depth} pushes it away from the camera. */
    public static void scroll(double notches, boolean depth) {
        AlpakaConfig config = AlpakaConfig.instance;
        if (depth) {
            config.itemZOffset = clamp(config.itemZOffset - (float) notches * DEPTH_STEP, OFFSET_MIN, OFFSET_MAX);
        } else {
            config.itemScale = clamp(config.itemScale * (float) Math.pow(SCALE_STEP, notches), SCALE_MIN, SCALE_MAX);
        }
        AlpakaConfig.save();
    }

    private static boolean rightArm() {
        Minecraft mc = Minecraft.getInstance();
        return mc == null || mc.options == null || mc.options.mainHand().get() == HumanoidArm.RIGHT;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}

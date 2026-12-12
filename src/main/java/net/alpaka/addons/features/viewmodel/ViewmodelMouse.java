package net.alpaka.addons.features.viewmodel;

import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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
    private static final float DEPTH_PER_PIXEL = 0.008f;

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
     * Turns the item like a ball under the pointer: sideways about the screen's vertical axis, up
     * and down about its horizontal one, or with {@code roll} sideways about the line of sight. The
     * turn is always taken on screen, whatever angle the item already has, and the result is then
     * written back as the sliders' pitch, yaw and roll.
     */
    public static void turn(double dx, double dy, boolean roll) {
        AlpakaConfig config = AlpakaConfig.instance;
        // The renderer mirrors yaw and roll for the left arm; working with the angles as drawn keeps
        // the turn going the way the mouse goes on either side.
        float side = rightArm() ? 1.0f : -1.0f;
        Quaternionf drawn = new Quaternionf().rotationXYZ(
                config.itemRotationX * Mth.DEG_TO_RAD,
                side * config.itemRotationY * Mth.DEG_TO_RAD,
                side * config.itemRotationZ * Mth.DEG_TO_RAD);
        float step = TURN_DEG_PER_PIXEL * Mth.DEG_TO_RAD;
        // The rotation is applied in the hand's frame, which faces the camera while no swing plays:
        // a turn about its axes is a turn on screen. Taken before the item's own angle, it acts in
        // that frame instead of along the item's already turned axes.
        if (roll) {
            drawn.rotateLocalZ((float) -dx * step);
        } else {
            drawn.rotateLocalY((float) dx * step);
            drawn.rotateLocalX((float) dy * step);
        }
        Vector3f angles = drawn.getEulerAnglesXYZ(new Vector3f());
        config.itemRotationX = Mth.wrapDegrees(angles.x * Mth.RAD_TO_DEG);
        config.itemRotationY = Mth.wrapDegrees(side * angles.y * Mth.RAD_TO_DEG);
        config.itemRotationZ = Mth.wrapDegrees(side * angles.z * Mth.RAD_TO_DEG);
        AlpakaConfig.save();
    }

    /**
     * Pushes the hand away or pulls it nearer by a vertical mouse movement in GUI pixels: up is
     * away, as if the item were slid along the ground in front of the camera.
     */
    public static void push(double dy) {
        AlpakaConfig config = AlpakaConfig.instance;
        config.itemZOffset = clamp(config.itemZOffset + (float) dy * DEPTH_PER_PIXEL, OFFSET_MIN, OFFSET_MAX);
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

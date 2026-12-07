package net.alpaka.addons.features.viewmodel;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Sword Blocking: while the use key is held with a sword in the main hand, the first-person
 * hand holds it in 1.8's blocking pose, and an attack in the meantime swings it in that pose as 1.7
 * did (the block-hit).
 *
 * Only a picture. Swords have no use animation since 1.9, so the game never blocks with one and the
 * server learns nothing from this: the mod reads whether the key is down and moves the hand
 * (ItemInHandRendererMixin). Whatever a right-click sends is the game's own doing, as without it.
 */
public final class SwordBlockAnimation {
    private SwordBlockAnimation() {}

    /** How far the main hand is into the blocking pose, 0 not at all to 1 fully, and when that was worked out. */
    private static float weight;
    private static long lastNanos;

    /** For the screenshot tour: block without the key, at this swing progress (or -1 for none). */
    private static boolean devBlocking;
    private static float devSwing = -1.0f;
    /** For the screenshot tour: a fixed point of the transition instead of the clock, or -1. */
    private static float devWeight = -1.0f;

    private static final Matrix4f SCRATCH_TO_HAND = new Matrix4f();
    private static final Matrix4f SCRATCH_FROM = new Matrix4f();
    private static final Vector3f SCRATCH_POS_A = new Vector3f();
    private static final Vector3f SCRATCH_POS_B = new Vector3f();
    private static final Vector3f SCRATCH_SCALE_A = new Vector3f();
    private static final Vector3f SCRATCH_SCALE_B = new Vector3f();
    private static final Quaternionf SCRATCH_ROT_A = new Quaternionf();
    private static final Quaternionf SCRATCH_ROT_B = new Quaternionf();

    /**
     * How far this hand's item is into the blocking pose this frame: 0 vanilla's pose, 1 the blocking
     * one, in between on the way in or out. Called once a frame, as the main hand is drawn; it eases
     * toward whether the player blocks now, over the Transition time.
     */
    public static float weight(InteractionHand hand, ItemStack item) {
        if (hand != InteractionHand.MAIN_HAND) return 0.0f;
        long now = System.nanoTime();
        float seconds = lastNanos == 0L ? 1.0f : (now - lastNanos) / 1.0e9f;
        lastNanos = now;
        // 1.8 blocked with swords only; other SkyBlock weapons (a flower, a bone) never had the pose.
        // Another item in hand, or an inspect, which has the hand to itself, ends the block at once.
        if (!AlpakaConfig.instance.swordBlockEnabled || !item.is(ItemTags.SWORDS) || ItemInspectFeature.currentPose() != null) {
            weight = 0.0f;
            return weight;
        }
        if (devWeight >= 0.0f) {
            weight = devWeight;
            return weight;
        }
        float target = blocking() ? 1.0f : 0.0f;
        if (weight == target) return weight;
        float transitionMs = AlpakaConfig.instance.swordBlockTransition;
        if (transitionMs <= 0.0f || devBlocking) {
            weight = target;
        } else {
            // Closes a fixed share of the gap per second, whatever the frame rate: fast at first, then
            // settling, both ways, and a reversal halfway carries on from where the sword is.
            // Within the Transition time it is 98% of the way there.
            float timeConstant = transitionMs / 4000.0f;
            weight += (target - weight) * (1.0f - (float) Math.exp(-seconds / timeConstant));
            if (Math.abs(target - weight) < 0.002f) weight = target;
        }
        return weight;
    }

    /** Whether the player holds the block now, with a sword in hand. */
    private static boolean blocking() {
        if (devBlocking) return true;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        return player != null && mc.gui.screen() == null && mc.options.keyUse.isDown()
                // An item the game really uses keeps its own animation.
                && !player.isUsingItem();
    }

    /**
     * Puts {@code into} (the blocking pose) {@code weight} of the way from {@code vanilla}, both seen
     * from {@code start}, the hand's pose before either placed the item: the position and the size
     * move in a straight line, the turn along the shortest arc.
     */
    public static void blend(PoseStack.Pose start, PoseStack.Pose vanilla, PoseStack.Pose into, float weight) {
        Matrix4f toHand = SCRATCH_TO_HAND.set(start.pose()).invert();
        Matrix4f from = SCRATCH_FROM.set(toHand).mul(vanilla.pose());
        Matrix4f to = toHand.mul(into.pose());
        Vector3f position = from.getTranslation(SCRATCH_POS_A).lerp(to.getTranslation(SCRATCH_POS_B), weight);
        Vector3f size = from.getScale(SCRATCH_SCALE_A).lerp(to.getScale(SCRATCH_SCALE_B), weight);
        Quaternionf turn = from.getNormalizedRotation(SCRATCH_ROT_A)
                .slerp(to.getNormalizedRotation(SCRATCH_ROT_B), weight);
        into.set(start);
        into.translate(position.x, position.y, position.z);
        into.rotate(turn);
        into.scale(size.x, size.y, size.z);
    }

    /**
     * Turns the hand into the blocking pose. Called in place of vanilla's placing of the item, right
     * after the arm is put in position (applyItemArmTransform), with the item's own first-person
     * transform still to come.
     *
     * The steps are 1.8's transformFirstPersonItem and doBlockTransformations. 1.8 scaled by 0.4 and
     * turned the hand 45 degrees in between; today's item models carry both in their first-person
     * transform instead (1.8's handheld transform, scaled by 0.4 and turned by 45 degrees, is exactly
     * today's), so the block's translation is scaled by 0.4 here and the 45 degrees are taken back at
     * the end. That way the sword lands where 1.8 drew it, and a resource pack's own sword transform
     * still applies on top.
     */
    public static void apply(PoseStack pose, HumanoidArm arm, float swingProgress) {
        float side = arm == HumanoidArm.RIGHT ? 1.0f : -1.0f;
        // 1.7 swung the sword in its blocking pose; 1.8 held it still.
        float swing = devSwing >= 0.0f ? devSwing : AlpakaConfig.instance.swordBlockHit ? swingProgress : 0.0f;
        float late = Mth.sin(swing * swing * Mth.PI);
        float mid = Mth.sin(Mth.sqrt(swing) * Mth.PI);
        // Through the pose itself: PoseStack's own rotate methods differ between 26.2 and 26.3.
        PoseStack.Pose last = pose.last();
        last.rotate(Axis.YP.rotationDegrees(side * (45.0f - late * 20.0f)));
        last.rotate(Axis.ZP.rotationDegrees(side * -mid * 20.0f));
        last.rotate(Axis.XP.rotationDegrees(-mid * 80.0f));
        last.translate(side * -0.2f, 0.08f, 0.0f);
        last.rotate(Axis.YP.rotationDegrees(side * 30.0f));
        last.rotate(Axis.XP.rotationDegrees(-80.0f));
        // 1.8's last 60 degrees, less the 45 the item's own transform turns it by.
        last.rotate(Axis.YP.rotationDegrees(side * 15.0f));
    }

    /** For the screenshot tour: holds the block (swing &lt; 0: no swing), or lets go with {@code blocking} false. */
    public static void devShow(boolean blocking, float swing) {
        devBlocking = blocking;
        devSwing = swing;
        devWeight = -1.0f;
    }

    /** For the screenshot tour: holds the transition at this point (0 vanilla, 1 blocking), or lets go with -1. */
    public static void devTransition(float at) {
        devWeight = at;
    }
}

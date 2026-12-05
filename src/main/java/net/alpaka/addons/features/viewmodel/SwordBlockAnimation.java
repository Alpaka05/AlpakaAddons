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

    /** For the screenshot tour: block without the key, at this swing progress (or -1 for none). */
    private static boolean devBlocking;
    private static float devSwing = -1.0f;

    /** Whether this hand's item is drawn in the blocking pose this frame. */
    public static boolean blocking(InteractionHand hand, ItemStack item) {
        if (!AlpakaConfig.instance.swordBlockEnabled || hand != InteractionHand.MAIN_HAND) return false;
        // 1.8 blocked with swords only; other SkyBlock weapons (a flower, a bone) never had the pose.
        if (!item.is(ItemTags.SWORDS)) return false;
        // An inspect has the hand to itself until it ends.
        if (ItemInspectFeature.currentPose() != null) return false;
        if (devBlocking) return true;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        return player != null && mc.gui.screen() == null && mc.options.keyUse.isDown()
                // An item the game really uses keeps its own animation.
                && !player.isUsingItem();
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
    }
}

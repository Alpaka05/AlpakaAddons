package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.playermodel.PlayerModelRenderer;
import net.alpaka.addons.features.viewmodel.HandItemLightingFeature;
import net.alpaka.addons.features.viewmodel.HandItemGlowFeature;
import net.alpaka.addons.features.viewmodel.SwingTrailFeature;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.phase.SimpleFeatureRenderPhase;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(SubmitNodeCollection.class)
public class SubmitNodeCollectionMixin {

    /*
     * Sees every item Submit the moment it is handed to a render phase. In 26.3 submitItem splits an
     * item into a Submit of its translucent quads for the translucent phase and one of its solid
     * quads for the solid phase (plus a third for the outline phase), so all call sites are covered. The object passes
     * through unchanged; the hand item features only note its identity while the hand renderer is
     * submitting.
     */
    @ModifyArg(
            method = "submitItem",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/phase/FeatureRenderPhase;submit(Lnet/minecraft/client/renderer/feature/submit/SubmitNode;)V")
    )
    private SubmitNode alpaka$rememberTranslucentHandItem(SubmitNode submit) {
        HandItemLightingFeature.onItemSubmitted(submit);
        HandItemGlowFeature.onItemSubmitted(submit);
        SwingTrailFeature.onItemSubmitted(submit);
        return submit;
    }

    @ModifyArg(
            method = "submitItem",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/phase/SimpleFeatureRenderPhase;submit(Lnet/minecraft/client/renderer/feature/submit/SubmitNode;)V")
    )
    private SubmitNode alpaka$rememberSolidHandItem(SubmitNode submit) {
        // The outline phase's copy of the item (Enchant Glow's mask) draws a silhouette, not the item.
        if (submit instanceof ItemFeatureRenderer.Submit item && item.outlineColor() != 0) return submit;
        HandItemLightingFeature.onItemSubmitted(submit);
        HandItemGlowFeature.onItemSubmitted(submit);
        SwingTrailFeature.onItemSubmitted(submit);
        return submit;
    }

    /*
     * Enchant Glow's outline: the shifted copies of the hand item's silhouette go into the outline
     * phase right before the silhouette itself, which is drawn over them (see
     * HandItemGlowFeature.outlineCopies). Every other submit passes as it is.
     */
    @WrapOperation(
            method = "submitItem",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/phase/SimpleFeatureRenderPhase;submit(Lnet/minecraft/client/renderer/feature/submit/SubmitNode;)V")
    )
    private void alpaka$enchantGlowOutline(SimpleFeatureRenderPhase phase, SubmitNode submit, Operation<Void> original) {
        if (submit instanceof ItemFeatureRenderer.Submit item) {
            for (ItemFeatureRenderer.Submit copy : HandItemGlowFeature.outlineCopies(item)) {
                original.call(phase, copy);
            }
        }
        original.call(phase, submit);
    }

    /*
     * The Player Model HUD's avatar wears its name tag without the dark band the world puts behind
     * it: on the HUD the band only covers what is behind the avatar.
     */
    @ModifyExpressionValue(
            method = "submitNameTag",
            // The first one is the band; 26.3 makes the faint see-through text color with a second.
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ARGB;color(FI)I", ordinal = 0)
    )
    private int alpaka$noBandOnPlayerModel(int background) {
        return PlayerModelRenderer.getDrawingAvatar() ? 0 : background;
    }
}

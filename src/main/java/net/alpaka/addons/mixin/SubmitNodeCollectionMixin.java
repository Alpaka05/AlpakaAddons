package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.alpaka.addons.features.playermodel.PlayerModelRenderer;
import net.alpaka.addons.features.viewmodel.HandItemLightingFeature;
import net.alpaka.addons.features.viewmodel.HandItemGlowFeature;
import net.alpaka.addons.features.viewmodel.SwingTrailFeature;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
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
     * Enchant Glow's outline: the silhouette of a hand item, made of quads or a special model, is
     * drawn again around itself (see HandItemGlowFeature.onSubmitted). The submit itself passes as
     * it is.
     */
    @ModifyArg(
            method = {"submitItem", "submitModel"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/phase/SimpleFeatureRenderPhase;submit(Lnet/minecraft/client/renderer/feature/submit/SubmitNode;)V")
    )
    private SubmitNode alpaka$enchantGlowOutline(SubmitNode submit) {
        HandItemGlowFeature.onSubmitted(submit);
        return submit;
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

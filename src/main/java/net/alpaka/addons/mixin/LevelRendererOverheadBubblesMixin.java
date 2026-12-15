package net.alpaka.addons.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.alpaka.addons.features.chat.OverheadBubbleRenderer;
import net.alpaka.addons.features.chat.OverheadChatBubbles;
import net.alpaka.addons.utils.AlpakaPerf;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Submits the Overhead Chat Bubbles right after the world's entities, while the render states they
 * were drawn from are still there: vanilla clears the list straight after, before Fabric's
 * COLLECT_SUBMITS runs. Those states are exactly the players drawn this frame, so a bubble only
 * shows over a body that is on screen. Cosmetic: without the hook there are no bubbles.
 */
@Mixin(LevelRenderer.class)
public class LevelRendererOverheadBubblesMixin {

    @Inject(method = "submitEntities", at = @At("TAIL"))
    private void alpaka$submitOverheadChatBubbles(PoseStack poseStack, LevelRenderState levelRenderState,
                                                  SubmitNodeCollector output, CallbackInfo ci) {
        if (!OverheadChatBubbles.hasBubbles()) return;
        long t = AlpakaPerf.begin(AlpakaPerf.Section.LEVEL_OVERLAYS);
        try {
            OverheadBubbleRenderer.submit(levelRenderState, output);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.LEVEL_OVERLAYS, t);
        }
    }
}

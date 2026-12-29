package net.alpaka.addons.mixin;

import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.commands.RenderPass;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Function;

/**
 * Keeps the mod's own shaders from crashing the game under "Improved Transparency".
 *
 * With that option on, the game draws everything that blends in the world through a set of three
 * pipelines per render type, and throws on a render type that has none. The block overlay and the
 * aura bring such a set; this is the safety net for any of the mod's render types that ends up in
 * those passes without one, whose geometry is then left out instead of crashing the game. In the
 * required mixin config, since whether the game crashes depends on it. Only
 * the mod's own render types; another mod's missing set still shows as the error it is.
 */
@Mixin(PreparedRenderType.class)
public class PreparedRenderTypeMixin {
    @Shadow @Final private String name;
    @Shadow @Final private Function<OitStage, RenderPipeline> pipelineProvider;

    @Inject(method = "drawFromBufferOit", at = @At("HEAD"), cancellable = true)
    private void alpaka$skipWithoutOitPipelines(StagedVertexBuffer.ExecuteInfo info, OitStage stage, RenderPass renderPass, CallbackInfo ci) {
        if (this.name.startsWith("alpaka_") && this.pipelineProvider.apply(stage) == null) ci.cancel();
    }
}

package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.pipeline.PipelineCache;
import net.alpaka.addons.client.gui.AlpakaPipelines;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.stream.Stream;

/**
 * Compiles the mod's own pipelines with vanilla's while resources load, rather than the first time
 * each is drawn, which would hold up that frame. See {@link AlpakaPipelines}.
 */
@Mixin(RenderPipelines.class)
public abstract class RenderPipelinesMixin {
    @ModifyReturnValue(method = "dynamicPipelinesToPrecompile", at = @At("RETURN"))
    private static Stream<PipelineCache.Key> alpaka$precompileOwn(Stream<PipelineCache.Key> vanilla,
                                                                  ShaderManager.PipelineCompilationContext context) {
        return Stream.concat(vanilla, AlpakaPipelines.toPrecompile(context.options().improvedTransparency).stream());
    }
}

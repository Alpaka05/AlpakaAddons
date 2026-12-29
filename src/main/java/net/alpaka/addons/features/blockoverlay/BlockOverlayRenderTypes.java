package net.alpaka.addons.features.blockoverlay;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import net.alpaka.addons.client.gui.AlpakaPipelines;
import net.alpaka.addons.compat.IrisCompat;
import net.alpaka.addons.mixin.RenderTypeInvoker;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The render types the block overlay is submitted with.
 *
 * Up to 26.1 the overlay was drawn immediately, and "ignore depth" worked by flipping a static flag
 * that a mixin on {@code DepthStencilState.depthTest()} read while the quads went to the GPU. Since
 * 26.2 the outline is only <em>submitted</em> during the level render and drawn later by the
 * feature renderer, batched with everything else of the same render type, so no flag set at
 * submission time can reach the draw. What decides the depth test now is the render type's own
 * pipeline - hence a second render type, identical to vanilla's debug quads except that its depth
 * test always passes.
 */
public final class BlockOverlayRenderTypes {

    private static RenderType noDepthQuads;
    private static RenderType noDepthLines;

    private BlockOverlayRenderTypes() {}

    /**
     * Builds the pipeline up front so it is precompiled together with vanilla's on resource reload,
     * rather than compiled the first frame the overlay is drawn through walls.
     */
    public static void init() {
        noDepthQuads();
        noDepthLines();
    }

    /** Position-color quads with the depth test switched off - the overlay seen through walls. */
    public static RenderType noDepthQuads() {
        if (noDepthQuads == null) {
            Function<OitStage, RenderPipeline> pipelines = seeThrough("block_overlay_no_depth", AlpakaPipelines::debugQuads);
            // Under a shader pack, the program vanilla's debug quads get (IrisCompat).
            IrisCompat.assignPipeline(pipelines.apply(null), "BASIC");
            noDepthQuads = RenderTypeInvoker.alpaka$create(
                "alpaka_block_overlay_no_depth",
                RenderSetup.builder(pipelines).sortOnUpload().createRenderSetup());
        }
        return noDepthQuads;
    }

    /** Vanilla's world lines with the depth test switched off - outlines seen through walls. */
    public static RenderType noDepthLines() {
        if (noDepthLines == null) {
            Function<OitStage, RenderPipeline> pipelines = seeThrough("lines_no_depth", AlpakaPipelines::lines);
            IrisCompat.assignPipeline(pipelines.apply(null), "LINES");
            noDepthLines = RenderTypeInvoker.alpaka$create(
                "alpaka_lines_no_depth",
                RenderSetup.builder(pipelines).createRenderSetup());
        }
        return noDepthLines;
    }

    /** Vanilla's pipelines for the same shader with a depth test that always passes, "Improved Transparency" included. */
    private static Function<OitStage, RenderPipeline> seeThrough(String name, Supplier<RenderPipeline.Builder> base) {
        return AlpakaPipelines.blended(name, base, builder -> builder
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false)), false);
    }

    /** The render type for the current settings: vanilla's debug quads, or the see-through copy. */
    public static RenderType current(boolean ignoreDepth) {
        return ignoreDepth ? noDepthQuads() : RenderTypes.debugQuads();
    }
}

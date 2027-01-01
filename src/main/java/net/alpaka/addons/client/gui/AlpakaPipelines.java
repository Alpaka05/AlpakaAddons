package net.alpaka.addons.client.gui;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.DebugPrimitiveRenderPipelineVariant;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What the mod's own render pipelines are built from, and the list of them that is compiled with
 * vanilla's.
 *
 * Since 26.4 vanilla has no snippets for its GUI, line, quad and entity pipelines any more, only
 * methods that build the finished ones, and its own list of pipelines to compile ahead is closed
 * once {@code RenderPipelines} is loaded. So the shared beginnings are written out here, and
 * {@code RenderPipelinesMixin} adds {@link #toPrecompile} to vanilla's list on every resource
 * load. A pipeline missing there would still work, only be compiled the first time it is drawn.
 *
 * A pipeline is compiled for one pass layout, so each is registered with the one it is drawn in.
 */
public final class AlpakaPipelines {
    private static final List<PipelineCache.Key> PIPELINES = new ArrayList<>();
    /** Only drawn with while "Improved Transparency" is on. */
    private static final List<PipelineCache.Key> OIT_PIPELINES = new ArrayList<>();

    private AlpakaPipelines() {}

    /** The pipelines to compile with vanilla's on a resource load. */
    public static synchronized List<PipelineCache.Key> toPrecompile(boolean improvedTransparency) {
        List<PipelineCache.Key> keys = new ArrayList<>(PIPELINES);
        keys.add(new PipelineCache.Key(vanillaQuads(null), RenderPassLayouts.COLOR_DEPTH.subpass(0)));
        if (improvedTransparency) {
            keys.addAll(OIT_PIPELINES);
            for (OitStage stage : OitStage.values()) keys.add(new PipelineCache.Key(vanillaQuads(stage), stage.subpass()));
        }
        return keys;
    }

    /**
     * Vanilla's own debug quads, which the block overlay and the highlights draw their fills with.
     * Since 26.4 vanilla leaves them out of its list, so the first fill of a session held up its frame.
     */
    private static RenderPipeline vanillaQuads(OitStage stage) {
        return RenderPipelines.debugPrimitive(new RenderPipelines.DebugPrimitiveParameters(DebugPrimitiveRenderPipelineVariant.QUADS, stage));
    }

    /** Has the pipeline compiled ahead for passes of this layout. */
    public static synchronized RenderPipeline register(RenderPipeline pipeline, RenderPassLayout layout) {
        PIPELINES.add(new PipelineCache.Key(pipeline, layout.subpass(0)));
        return pipeline;
    }

    private static synchronized void registerOit(RenderPipeline pipeline, OitStage stage) {
        OIT_PIPELINES.add(new PipelineCache.Key(pipeline, stage.subpass()));
    }

    /** What vanilla builds its GUI fills from, without the shaders and the vertex layout. */
    static RenderPipeline.Builder gui() {
        return gui(BlendFunction.TRANSLUCENT);
    }

    /** With a blending of its own: the first color target a builder is given wins, so it can't be changed after. */
    private static RenderPipeline.Builder gui(BlendFunction blending) {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withColorTargetState(new ColorTargetState(blending))
                .withPrimitiveTopology(PrimitiveTopology.QUADS);
    }

    /** {@link #gui()} with the sampler of vanilla's textured blits, Sampler0. */
    public static RenderPipeline.Builder guiTextured() {
        return guiTextured(BlendFunction.TRANSLUCENT);
    }

    /** {@link #guiTextured()} with a blending of its own. */
    static RenderPipeline.Builder guiTextured(BlendFunction blending) {
        return gui(blending).withBindGroupLayout(BindGroupLayouts.SAMPLER0);
    }

    /** A pass over a whole target: one triangle, its corners made by the vertex shader. */
    public static RenderPipeline.Builder fullscreen() {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withVertexShader(Identifier.withDefaultNamespace("core/screentriangle"));
    }

    /** Vanilla's debug quads: plain colored quads in the world, seen from both sides. */
    public static RenderPipeline.Builder debugQuads() {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withVertexShader(Identifier.withDefaultNamespace("core/position_color"))
                .withFragmentShader(Identifier.withDefaultNamespace("core/position_color"))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withCull(false);
    }

    /** Vanilla's lines in the world. */
    public static RenderPipeline.Builder lines() {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.FOG)
                .withVertexShader(Identifier.withDefaultNamespace("core/rendertype_lines"))
                .withFragmentShader(Identifier.withDefaultNamespace("core/rendertype_lines"))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH)
                .withPrimitiveTopology(PrimitiveTopology.LINES)
                .withCull(false);
    }

    /**
     * The pipelines of a render type that blends in the world, for {@code RenderSetup.builder}: one
     * for normal drawing, and the three "Improved Transparency" draws it through instead, which
     * bring their own blending. Vanilla refuses a render type without them while that is on.
     *
     * @param base      the shaders and vertex layout they share, without a color target, since the
     *                  first one named wins and the three name their own; new on every call
     * @param normal    what only normal drawing adds: its blending and depth test
     * @param depthTest whether the three test depth; without it they are seen through walls
     */
    public static Function<OitStage, RenderPipeline> blended(String name, Supplier<RenderPipeline.Builder> base,
                                                             Consumer<RenderPipeline.Builder> normal, boolean depthTest) {
        RenderPipeline.Builder builder = base.get().withLocation(id(name));
        normal.accept(builder);
        RenderPipeline plain = register(builder.build(), RenderPassLayouts.COLOR_DEPTH);

        Map<OitStage, RenderPipeline> stages = new EnumMap<>(OitStage.class);
        for (OitStage stage : OitStage.values()) {
            RenderPipeline.Builder oit = base.get().withSnippet(switch (stage) {
                case DEPTH_BOUNDS -> RenderPipelines.OIT_DEPTH_BOUNDS_SNIPPET;
                case TRANSMITTANCE -> RenderPipelines.OIT_TRANSMITTANCE_SNIPPET;
                case ACCUMULATE -> RenderPipelines.OIT_ACCUMULATE_SNIPPET;
            }).withLocation(id("oit_" + stage.name().toLowerCase(java.util.Locale.ROOT) + "_" + name));
            if (!depthTest) oit.withDepthStencilState(Optional.<DepthStencilState>empty());
            RenderPipeline pipeline = oit.build();
            registerOit(pipeline, stage);
            stages.put(stage, pipeline);
        }
        return stage -> stage == null ? plain : stages.get(stage);
    }

    public static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath("alpaka", "pipeline/" + name);
    }
}

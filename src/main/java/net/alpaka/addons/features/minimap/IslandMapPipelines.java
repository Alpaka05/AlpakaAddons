package net.alpaka.addons.features.minimap;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.alpaka.addons.mixin.RenderPipelinesAccessor;
import net.minecraft.resources.Identifier;

/**
 * The map's own render pipeline: the island drawn from the ring texture into a quad, cut to a
 * circle or a rounded square. See {@link IslandMapRenderState} and the shaders
 * {@code core/island_map}.
 *
 * Built on vanilla's textured GUI snippet, so it blends and targets the GUI like every other GUI
 * pipeline. Registered through vanilla's registry at client start, before the shader manager
 * compiles, like {@code AlpakaGuiPipelines}.
 */
public final class IslandMapPipelines {
    private static RenderPipeline map;

    private IslandMapPipelines() {}

    public static void init() {
        map();
    }

    public static RenderPipeline map() {
        if (map == null) {
            map = RenderPipelinesAccessor.alpaka$register(
                    RenderPipeline.builder(RenderPipelinesAccessor.alpaka$guiTexturedSnippet())
                            .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/gui_island_map"))
                            .withVertexShader(Identifier.fromNamespaceAndPath("alpaka", "core/island_map"))
                            .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/island_map"))
                            .withVertexBinding(0, DefaultVertexFormat.ENTITY)
                            .build());
        }
        return map;
    }
}

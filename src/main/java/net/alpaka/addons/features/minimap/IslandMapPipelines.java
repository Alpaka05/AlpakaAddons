package net.alpaka.addons.features.minimap;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import net.alpaka.addons.mixin.RenderPipelinesAccessor;
import net.minecraft.resources.Identifier;

/**
 * The map's own render pipelines: the island drawn from the ring texture into a quad, cut to a
 * circle or a rounded square (see {@link IslandMapRenderState} and the shaders
 * {@code core/island_map}), the blocks of the 3D map ({@link VoxelPicture},
 * {@code core/island_voxels}), and what the full map is laid on ({@link MapSheet},
 * {@code core/map_sheet} and {@code core/map_picture}).
 *
 * Built on vanilla's textured GUI snippet, so it blends and targets the GUI like every other GUI
 * pipeline. Registered through vanilla's registry at client start, before the shader manager
 * compiles, like {@code AlpakaGuiPipelines}.
 */
public final class IslandMapPipelines {
    private static RenderPipeline map;
    private static RenderPipeline voxels;
    private static RenderPipeline sheet;
    private static RenderPipeline picture;

    private IslandMapPipelines() {}

    public static void init() {
        map();
        voxels();
        sheet();
        picture();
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

    /** The parchment and everything drawn on it by shape; the kind is among the quad's numbers ({@link MapSheetRenderState}). */
    public static RenderPipeline sheet() {
        if (sheet == null) sheet = onPaper(RenderPipelinesAccessor.alpaka$guiSnippet(), "gui_map_sheet", "map_sheet");
        return sheet;
    }

    /** The 3D map's picture on the parchment ({@link VoxelPictureRenderState}). */
    public static RenderPipeline picture() {
        if (picture == null) picture = onPaper(RenderPipelinesAccessor.alpaka$guiTexturedSnippet(), "gui_map_picture", "map_picture");
        return picture;
    }

    /** Both take their quads the way the mod's rounded rectangles do, so they share those' vertex shader. */
    private static RenderPipeline onPaper(RenderPipeline.Snippet snippet, String name, String fragmentShader) {
        return RenderPipelinesAccessor.alpaka$register(
                RenderPipeline.builder(snippet)
                        .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/" + name))
                        .withVertexShader(Identifier.fromNamespaceAndPath("alpaka", "core/rounded_rect"))
                        .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/" + fragmentShader))
                        .withVertexBinding(0, DefaultVertexFormat.ENTITY)
                        .build());
    }

    /**
     * The 3D map's: colored rectangles in space, nearer ones hiding those behind, into a picture of
     * the map's own ({@link VoxelPicture}). No blending: every face is solid.
     */
    public static RenderPipeline voxels() {
        if (voxels == null) {
            voxels = RenderPipelinesAccessor.alpaka$register(
                    RenderPipeline.builder()
                            .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/island_voxels"))
                            .withVertexShader(Identifier.fromNamespaceAndPath("alpaka", "core/island_voxels"))
                            .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/island_voxels"))
                            .withBindGroupLayout(BindGroupLayout.builder()
                                    .withUniform("IslandCamera", UniformType.UNIFORM_BUFFER)
                                    .build())
                            .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                            .withPrimitiveTopology(PrimitiveTopology.QUADS)
                            .withColorTargetState(ColorTargetState.DEFAULT)
                            .withDepthStencilState(DepthStencilState.DEFAULT)
                            .withCull(true)
                            .build());
        }
        return voxels;
    }
}

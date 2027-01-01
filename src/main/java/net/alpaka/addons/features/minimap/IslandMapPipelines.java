package net.alpaka.addons.features.minimap;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import net.alpaka.addons.client.gui.AlpakaPipelines;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.Identifier;

/**
 * The map's own render pipelines: the island drawn from the ring texture into a quad, cut to a
 * circle or a rounded square (see {@link IslandMapRenderState} and the shaders
 * {@code core/island_map}), the blocks of the 3D map ({@link VoxelPicture},
 * {@code core/island_voxels}) and their picture on the full map's paper
 * ({@link VoxelPictureRenderState}, {@code core/map_picture}).
 *
 * Built like vanilla's textured GUI pipeline, so it blends and targets the GUI like every other GUI
 * pipeline. Registered at client start, before the shader manager compiles, like
 * {@code AlpakaGuiPipelines}.
 */
public final class IslandMapPipelines {
    private static GuiPipeline map;
    private static RenderPipeline voxels;
    private static GuiPipeline picture;

    private IslandMapPipelines() {}

    public static void init() {
        map();
        voxels();
        picture();
    }

    public static GuiPipeline map() {
        if (map == null) {
            map = gui(
                    AlpakaPipelines.guiTextured()
                            .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/gui_island_map"))
                            .withVertexShader(Identifier.fromNamespaceAndPath("alpaka", "core/island_map"))
                            .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/island_map"))
                            .withVertexBinding(0, DefaultVertexFormat.ENTITY)
                            .build());
        }
        return map;
    }

    /**
     * The 3D map's picture on the paper ({@link VoxelPictureRenderState}). It takes its quad the way the
     * mod's rounded rectangles do, so it shares their vertex shader.
     */
    public static GuiPipeline picture() {
        if (picture == null) {
            picture = gui(
                    AlpakaPipelines.guiTextured()
                            .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/gui_map_picture"))
                            .withVertexShader(Identifier.fromNamespaceAndPath("alpaka", "core/rounded_rect"))
                            .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "core/map_picture"))
                            .withVertexBinding(0, DefaultVertexFormat.ENTITY)
                            .build());
        }
        return picture;
    }

    /**
     * The 3D map's: colored rectangles in space, nearer ones hiding those behind, into a picture of
     * the map's own ({@link VoxelPicture}). No blending: every face is solid.
     */
    public static RenderPipeline voxels() {
        if (voxels == null) {
            voxels = AlpakaPipelines.register(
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
                            .build(), RenderPassLayouts.COLOR_DEPTH);
        }
        return voxels;
    }

    /** The GUI is drawn in a pass with a color target alone. */
    private static GuiPipeline gui(RenderPipeline pipeline) {
        AlpakaPipelines.register(pipeline, RenderPassLayouts.COLOR_ONLY);
        return GuiPipeline.of(() -> pipeline);
    }
}

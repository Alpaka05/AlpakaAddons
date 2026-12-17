package net.alpaka.addons.features.photomode;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.mixin.RenderPipelinesAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Photo Mode on the GPU: the one pass that puts the filters on the finished world, and the readback
 * that turns the frame into a photo.
 *
 * The pass runs after vanilla's own post effects, before the GUI, so the overlay is drawn on top of
 * the filtered picture and never ends up in a photo. It reads the frame from a copy (a pass cannot
 * sample the texture it draws into) and the level's depth, which {@code GameRendererPhotoModeMixin}
 * keeps for it, and draws the result back over the frame. The copy and the small uniform buffer
 * are made when Photo Mode opens or the window changes size, never per frame, and the copy is let
 * go when Photo Mode closes.
 */
final class PhotoModePass {
    private PhotoModePass() {}

    /** Bytes of the PhotoConfig block: nine vec4. */
    private static final int CONFIG_SIZE = 9 * 16;

    private static RenderPipeline pipeline;
    /** The frame copied aside for the pass to read; null while Photo Mode is closed. */
    private static TextureTarget copy;
    private static GpuBuffer config;
    /** Targets replaced or let go, closed a little later once no frame in flight can use them. */
    private static final List<TextureTarget> RETIRED = new ArrayList<>();
    private static int frameCounter;
    /** The photo's frame in this frame's pixels, kept so the pass allocates nothing per frame. */
    private static final int[] FRAME = new int[4];
    /** Set when the pass failed once; it then stays off for the session instead of failing every frame. */
    private static boolean broken;

    /** Registers the pipeline at start-up, so the game compiles it with its own. */
    static void init() {
        pipeline();
    }

    static RenderPipeline pipeline() {
        if (pipeline == null) {
            pipeline = RenderPipelinesAccessor.alpaka$register(
                    RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                            .withLocation(Identifier.fromNamespaceAndPath("alpaka", "pipeline/photo_mode"))
                            .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                            .withFragmentShader(Identifier.fromNamespaceAndPath("alpaka", "post/photo_mode"))
                            .withBindGroupLayout(BindGroupLayout.builder()
                                    .withUniform("InSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                    .withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                                    .withUniform("PhotoConfig", UniformType.UNIFORM_BUFFER)
                                    .build())
                            // It draws over the main target, whose color format this is; since 26.3 a
                            // pipeline without a color target state draws nowhere.
                            .withColorTargetState(ColorTargetState.DEFAULT)
                            .build());
        }
        return pipeline;
    }

    static boolean isBroken() {
        return broken;
    }

    /**
     * Puts the filters on the frame in {@code main}. {@code depthKept} says whether the level's depth
     * survived to this point this frame; without it the depth of field is left out. Returns whether
     * the pass drew.
     */
    static boolean run(RenderTarget main, PhotoGrade grade, PhotoAspect aspect, boolean depthKept) {
        if (broken) return false;
        GpuTexture color = main.getColorTexture();
        if (color == null || main.getDepthTextureView() == null || main.width <= 0 || main.height <= 0) return false;
        try {
            closeRetired();
            ensureTargets(main.width, main.height);
            writeConfig(main, grade, aspect, depthKept);
            CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
            encoder.copyTextureToTexture(color, copy.getColorTexture(), 0, 0, 0, 0, 0, main.width, main.height);
            try (RenderPass pass = encoder.createRenderPass(() -> "Alpaka photo mode", main.getColorTextureView(), Optional.empty())) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline()));
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("PhotoConfig", config);
                pass.setUniform("InSampler", copy.getColorTextureView(),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                pass.setUniform("DepthSampler", main.getDepthTextureView(),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
                pass.draw(3, 1, 0, 0);
            }
            return true;
        } catch (RuntimeException e) {
            broken = true;
            AlpakaAddons.LOGGER.error("Photo Mode's filter pass failed; the filters stay off until the game restarts", e);
            return false;
        }
    }

    /** The copy, made for this frame size, or made again if the window changed. */
    private static void ensureTargets(int width, int height) {
        if (copy == null || copy.width != width || copy.height != height) {
            if (copy != null) RETIRED.add(copy);
            copy = new TextureTarget("Alpaka photo mode", width, height, ColorTargetState.DEFAULT.format(), null);
        }
        if (config == null) {
            config = RenderSystem.getDevice().createBuffer(() -> "Alpaka photo mode config",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, CONFIG_SIZE);
        }
    }

    private static void writeConfig(RenderTarget main, PhotoGrade grade, PhotoAspect aspect, boolean depthKept) {
        int[] frame = FRAME;
        aspect.fit(main.width, main.height, frame);
        float[] m = grade.matrix;
        // Distance in blocks from the depth buffer, from the level's own projection: depth d at view
        // distance z gives z = m32 / (ndc + m22), with ndc = d on a 0..1 depth range and 2d - 1 on
        // OpenGL's -1..1. Both come out as A / (d + B).
        Matrix4f projection = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.projectionMatrix;
        boolean zeroToOne = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
        float depthA = zeroToOne ? projection.m32() : projection.m32() * 0.5f;
        float depthB = zeroToOne ? projection.m22() : (projection.m22() - 1.0f) * 0.5f;
        boolean depthOfField = depthKept && grade.aperture > 0.0f && depthA > 0.0f;
        float blurRadius = depthOfField ? grade.blur * frame[3] : 0.0f;
        float grainCell = Math.max(1.0f, main.height / 1080.0f);
        frameCounter = (frameCounter + 1) & 0xFFFF;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            Std140Builder block = Std140Builder.onStack(stack, CONFIG_SIZE)
                    .putVec4(m[0], m[1], m[2], grade.exposure)
                    .putVec4(m[3], m[4], m[5], grade.white)
                    .putVec4(m[6], m[7], m[8], grade.saturation)
                    .putVec4(grade.lift[0], grade.lift[1], grade.lift[2], grade.curve)
                    .putVec4(grade.gain[0], grade.gain[1], grade.gain[2], grade.vignette)
                    .putVec4(frame[0], frame[1], frame[0] + frame[2], frame[1] + frame[3])
                    .putVec4(depthA, depthB, grade.focus, depthOfField ? grade.aperture : 0.0f)
                    .putVec4(blurRadius, grade.grain, grainCell, grade.colorIsNeutral() ? 0.0f : 1.0f)
                    .putVec4(frameCounter, 0.0f, 0.0f, 0.0f);
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(config.slice(), block.get());
        }
    }

    /**
     * Reads the frame inside the photo's frame back from the GPU and hands it over as an image, top
     * row first, once the GPU got there; null if that failed. Called right after {@link #run}, so
     * it holds the filtered world and nothing of the GUI. The image belongs to the callback.
     *
     * {@code filtered} says whether the pass drew this frame, which leaves every pixel opaque; if
     * it did not, the alpha the world left behind is set to opaque here, as vanilla's screenshots do.
     */
    static void capture(RenderTarget main, PhotoAspect aspect, boolean filtered, Consumer<NativeImage> done) {
        GpuTexture color = main.getColorTexture();
        if (color == null || main.width <= 0 || main.height <= 0) {
            done.accept(null);
            return;
        }
        int[] frame = aspect.fit(main.width, main.height);
        int width = frame[2];
        int height = frame[3];
        long rowBytes = (long) width * color.getFormat().blockSize();
        GpuBuffer buffer;
        try {
            buffer = RenderSystem.getDevice().createBuffer(() -> "Alpaka photo",
                    GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, rowBytes * height);
        } catch (RuntimeException e) {
            AlpakaAddons.LOGGER.error("Could not set aside memory for a photo of {}x{}", width, height, e);
            done.accept(null);
            return;
        }
        // The bars are equally wide on both sides (PhotoAspect.fit), so the frame is in the same
        // place whether the texture's rows run up or down.
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(color, buffer, 0L, () -> {
            NativeImage image = null;
            try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
                image = new NativeImage(width, height, false);
                long from = MemoryUtil.memAddress(view.data());
                long to = image.getPointer();
                // The rows come bottom first, as the game's own screenshots read them. Both sides
                // hold RGBA bytes, so whole rows go over as they are.
                for (int row = 0; row < height; row++) {
                    MemoryUtil.memCopy(from + row * rowBytes, to + (height - 1 - row) * rowBytes, rowBytes);
                }
                if (!filtered) {
                    long end = to + rowBytes * height;
                    for (long alpha = to + 3; alpha < end; alpha += 4) MemoryUtil.memPutByte(alpha, (byte) 0xFF);
                }
            } catch (RuntimeException e) {
                AlpakaAddons.LOGGER.error("Could not read the photo back from the GPU", e);
                if (image != null) image.close();
                image = null;
            } finally {
                buffer.close();
            }
            done.accept(image);
        }, 0, frame[0], frame[1], width, height);
    }

    /** Lets the copy go when Photo Mode closes; it is closed a little later, see {@link #closeRetired}. */
    static void release() {
        if (copy != null) RETIRED.add(copy);
        copy = null;
    }

    /**
     * Closes the targets let go before. Called from the next run, or from the client tick once Photo
     * Mode is closed: by then the frames that drew with them are done.
     */
    static void closeRetired() {
        if (RETIRED.isEmpty()) return;
        for (TextureTarget old : RETIRED) old.destroyBuffers();
        RETIRED.clear();
    }

    static boolean hasRetired() {
        return !RETIRED.isEmpty();
    }
}

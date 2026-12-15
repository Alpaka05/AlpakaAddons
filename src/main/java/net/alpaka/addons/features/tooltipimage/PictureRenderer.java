package net.alpaka.addons.features.tooltipimage;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.compat.OptionalHooksPlugin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.WindowRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Vector4f;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Consumer;

/**
 * Draws a picture off screen: the game's own GUI renderer, run a second time into a target of the
 * picture's size that starts out transparent, so a tooltip or a menu comes out exactly as the game
 * draws it - fonts, Hypixel's colors, the tooltip frame, items with their glint - with nothing of
 * the world behind it.
 *
 * The renderer is vanilla's {@link GuiRenderer} with a render state of its own. Two things tie a
 * GUI renderer to the screen, and both are bent for the length of this one pass:
 * <ul>
 *   <li>it draws into {@code GameRenderer.mainRenderTarget()}; GuiRendererPictureMixin hands it the
 *       picture's target instead, for this renderer only;</li>
 *   <li>it sizes its projection, item atlas and scissors from the window's render state, which is
 *       set to the picture's size and scale while it runs and put back right after.</li>
 * </ul>
 * It runs at the frame's GUI step (GameRendererPictureMixin), right after the screen itself was
 * drawn, while the GUI's lighting and light map are still set up: items lit any other way come out
 * too dark. The pixels are read back once the GPU is done, like vanilla's screenshots.
 *
 * Nothing here works without both hooks. They are optional ({@code alpaka.cosmetic.mixins.json}),
 * so before anything is drawn {@link #available} asks whether they applied: without the first,
 * the picture would be drawn over the game's own frame.
 */
public final class PictureRenderer {
    private PictureRenderer() {}

    /** A picture to draw: its size in GUI pixels, the scale, what goes on it, and who gets the pixels. */
    record Job(int guiWidth, int guiHeight, int scale, Consumer<GuiGraphicsExtractor> draw,
               Consumer<Pixels> done, Consumer<String> failed) {}

    /** What came back: 0xAARRGGBB, premultiplied as the GUI leaves it, rows from the top. */
    record Pixels(int[] argb, int width, int height) {}

    private static final Vector4f TRANSPARENT = new Vector4f(0.0f, 0.0f, 0.0f, 0.0f);

    private static final String TARGET_MIXIN = "net.alpaka.addons.mixin.GuiRendererPictureMixin";
    private static final String TARGET_HANDLER = "alpaka$pictureTarget";
    private static final String STEP_MIXIN = "net.alpaka.addons.mixin.GameRendererPictureMixin";
    private static final String STEP_HANDLER = "alpaka$drawPictures";

    private static final ArrayDeque<Job> PENDING = new ArrayDeque<>();

    private static GuiRenderState state;
    private static GuiRenderer renderer;
    /** The picture's target while its pass runs; null the rest of the time. */
    private static RenderTarget drawingInto;
    private static Boolean hooked;

    /** Whether both hooks are in place, so a picture can be drawn at all. Asked once. */
    static boolean available() {
        if (hooked == null) {
            hooked = OptionalHooksPlugin.hooked(TARGET_MIXIN, TARGET_HANDLER)
                    && OptionalHooksPlugin.hooked(STEP_MIXIN, STEP_HANDLER);
            if (!hooked) {
                AlpakaAddons.LOGGER.warn("Tooltip & Menu Images: the GUI renderer could not be hooked (another mod, or a newer Minecraft), so pictures are off");
            }
        }
        return hooked;
    }

    /** The longest side the graphics card takes for a picture, and never more than {@link PictureLayout#MAX_EDGE}. */
    static int maxEdge() {
        try {
            return Math.min(PictureLayout.MAX_EDGE, RenderSystem.getDevice().getDeviceInfo().limits().maxTextureSize());
        } catch (RuntimeException e) {
            return 4096;
        }
    }

    /** Queues a picture; it is drawn at the next frame's GUI step. Render thread only. */
    static void submit(Job job) {
        PENDING.add(job);
    }

    /**
     * The picture's target for a draw of this renderer, or null when it is the game's own renderer
     * (or no picture is being drawn), which then draws to the screen as always.
     */
    public static RenderTarget targetFor(GuiRenderer guiRenderer) {
        return guiRenderer == renderer ? drawingInto : null;
    }

    /** Called every frame at the GUI step; does nothing unless a picture is waiting. */
    public static void drawPending() {
        if (PENDING.isEmpty()) return;
        Job job;
        while ((job = PENDING.poll()) != null) {
            try {
                draw(job);
            } catch (RuntimeException e) {
                AlpakaAddons.LOGGER.error("Tooltip & Menu Images: drawing the picture failed", e);
                job.failed().accept("drawing it failed");
            }
        }
    }

    private static void draw(Job job) {
        Minecraft mc = Minecraft.getInstance();
        if (renderer == null) {
            state = new GuiRenderState();
            // No picture-in-picture renderers: tooltips and chest menus draw none (no entities,
            // skins or books), and a picture should never hold state of the screen's.
            renderer = new GuiRenderer(state, mc.gameRenderer.featureRenderDispatcher(), List.of());
        }
        int width = job.guiWidth() * job.scale();
        int height = job.guiHeight() * job.scale();
        TextureTarget target = new TextureTarget("Alpaka picture", width, height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
        boolean handedOver = false;
        try {
            GpuDevice device = RenderSystem.getDevice();
            device.createCommandEncoder().clearColorAndDepthTextures(target.getColorTexture(), TRANSPARENT, target.getDepthTexture(), 0.0);

            // The mouse far outside, so nothing on the picture counts as hovered.
            job.draw().accept(new GuiGraphicsExtractor(mc, state, -10_000, -10_000));

            WindowRenderState window = mc.gameRenderer.gameRenderState().windowRenderState;
            int windowWidth = window.width;
            int windowHeight = window.height;
            int guiScale = window.guiScale;
            RenderSystem.backupProjectionMatrix();
            drawingInto = target;
            try {
                window.width = width;
                window.height = height;
                window.guiScale = job.scale();
                renderer.render();
                renderer.endFrame();
            } finally {
                drawingInto = null;
                window.width = windowWidth;
                window.height = windowHeight;
                window.guiScale = guiScale;
                RenderSystem.restoreProjectionMatrix();
            }
            readBack(target, width, height, job);
            handedOver = true;
        } finally {
            if (!handedOver) target.destroyBuffers();
        }
    }

    /**
     * Copies the picture into a buffer and reads it once the GPU is done, as vanilla's screenshots
     * do; the target is freed there. The GPU's rows run from the bottom up.
     */
    private static void readBack(TextureTarget target, int width, int height, Job job) {
        GpuTexture color = target.getColorTexture();
        int block = color.getFormat().blockSize();
        GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Alpaka picture readback",
                GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) width * height * block);
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(color, buffer, 0L, () -> {
            int[] argb = new int[width * height];
            try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
                ByteBuffer data = view.data();
                for (int row = 0; row < height; row++) {
                    int from = row * width * block;
                    int to = (height - 1 - row) * width;
                    for (int x = 0; x < width; x++) {
                        int at = from + x * block;
                        int r = data.get(at) & 0xFF;
                        int g = data.get(at + 1) & 0xFF;
                        int b = data.get(at + 2) & 0xFF;
                        int a = data.get(at + 3) & 0xFF;
                        argb[to + x] = (a << 24) | (r << 16) | (g << 8) | b;
                    }
                }
            } catch (RuntimeException e) {
                AlpakaAddons.LOGGER.error("Tooltip & Menu Images: reading the picture back failed", e);
                job.failed().accept("reading it back failed");
                return;
            } finally {
                buffer.close();
                target.destroyBuffers();
            }
            job.done().accept(new Pixels(argb, width, height));
        }, 0);
    }
}

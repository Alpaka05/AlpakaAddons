package net.alpaka.addons.features.inventorybackground;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.PointerBuffer;
import org.lwjgl.stb.STBImage;
import org.lwjgl.stb.STBImageResize;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Inventory Background: a picture of the player's own choosing behind every container screen, in
 * place of vanilla's dark tint.
 *
 * The chosen file is copied into the config folder, so the background stays when the original is
 * moved or deleted. PNG and JPG are read with stb_image, which the game ships anyway; vanilla's own
 * reader takes PNG only. Picking and decoding run off the render thread, because the file dialog
 * blocks until it is closed and a large photo takes a moment to decode.
 */
public final class InventoryBackground {
    private static final Logger LOGGER = LoggerFactory.getLogger("alpaka/inventory-background");
    private static final Identifier TEXTURE_ID = Identifier.fromNamespaceAndPath("alpaka", "inventory_background");
    /** Larger pictures are scaled down to this on their longer side; more only costs video memory. */
    private static final int MAX_SIDE = 3840;

    /** The decoded picture, waiting for the render thread to upload it. */
    private static volatile NativeImage pending;
    private static int textureWidth;
    private static int textureHeight;
    private static boolean textureReady;
    private static boolean loadStarted;
    private static volatile boolean dialogOpen;

    private InventoryBackground() {}

    /** Where the copy of the chosen picture lives. */
    public static Path storedFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("alpaka-inventory-background.img");
    }

    /** The name of the chosen picture for the config list, or a hint when there is none. */
    public static String chosenName() {
        String name = AlpakaConfig.instance.inventoryBackgroundFileName;
        return name == null || name.isEmpty() ? "No image chosen" : name;
    }

    /** Opens the system's file dialog and, once a picture is picked, makes it the background. */
    public static void chooseImage() {
        if (dialogOpen) return;
        dialogOpen = true;
        Thread thread = new Thread(() -> {
            try {
                String picked = openDialog();
                if (picked == null) return;
                Path source = Path.of(picked);
                NativeImage image = decode(Files.readAllBytes(source));
                if (image == null) {
                    notifyOnMainThread("Image Not Loaded", "That file is not a PNG or JPG the game can read.");
                    return;
                }
                Path target = storedFile();
                Files.createDirectories(target.getParent());
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                String fileName = source.getFileName().toString();
                Minecraft.getInstance().execute(() -> {
                    replacePending(image);
                    AlpakaConfig.instance.inventoryBackgroundFileName = fileName;
                    AlpakaConfig.instance.inventoryBackgroundEnabled = true;
                    AlpakaConfig.save();
                    AlpakaNotifications.send("Inventory Background Set", fileName);
                });
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("Could not set the inventory background", e);
                notifyOnMainThread("Image Not Loaded", "The file could not be read.");
            } finally {
                dialogOpen = false;
            }
        }, "Alpaka Inventory Background");
        thread.setDaemon(true);
        thread.start();
    }

    private static String openDialog() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer filters = stack.mallocPointer(3);
            filters.put(stack.UTF8("*.png"));
            filters.put(stack.UTF8("*.jpg"));
            filters.put(stack.UTF8("*.jpeg"));
            filters.flip();
            String start = System.getProperty("user.home") + java.io.File.separator;
            return TinyFileDialogs.tinyfd_openFileDialog("Choose Inventory Background", start, filters,
                    "Images (PNG, JPG)", false);
        }
    }

    private static void notifyOnMainThread(String title, String body) {
        Minecraft.getInstance().execute(() -> AlpakaNotifications.send(title, body));
    }

    /**
     * Reads a PNG or JPG into an image the game can upload, scaled down when it is larger than
     * {@link #MAX_SIDE}. Null when stb_image cannot read the bytes.
     */
    static NativeImage decode(byte[] bytes) {
        ByteBuffer encoded = MemoryUtil.memAlloc(bytes.length);
        try {
            encoded.put(bytes).flip();
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer w = stack.mallocInt(1);
                IntBuffer h = stack.mallocInt(1);
                IntBuffer channels = stack.mallocInt(1);
                ByteBuffer pixels = STBImage.stbi_load_from_memory(encoded, w, h, channels, 4);
                if (pixels == null) return null;
                try {
                    int width = w.get(0);
                    int height = h.get(0);
                    if (width <= 0 || height <= 0) return null;
                    double scale = Math.min(1.0, (double) MAX_SIDE / Math.max(width, height));
                    int outW = Math.max(1, (int) Math.round(width * scale));
                    int outH = Math.max(1, (int) Math.round(height * scale));
                    NativeImage image = new NativeImage(NativeImage.Format.RGBA, outW, outH, false);
                    if (outW == width && outH == height) {
                        MemoryUtil.memCopy(MemoryUtil.memAddress(pixels), image.getPointer(), (long) width * height * 4L);
                    } else {
                        ByteBuffer out = MemoryUtil.memByteBuffer(image.getPointer(), outW * outH * 4);
                        STBImageResize.stbir_resize_uint8_linear(pixels, width, height, 0,
                                out, outW, outH, 0, STBImageResize.STBIR_RGBA);
                    }
                    return image;
                } finally {
                    STBImage.stbi_image_free(pixels);
                }
            }
        } finally {
            MemoryUtil.memFree(encoded);
        }
    }

    private static void replacePending(NativeImage image) {
        NativeImage old = pending;
        pending = image;
        if (old != null) old.close();
    }

    /** Reads the stored picture once, in the background, the first time a container wants it. */
    private static void startLoad() {
        loadStarted = true;
        Path file = storedFile();
        if (!Files.isRegularFile(file)) return;
        Thread thread = new Thread(() -> {
            try {
                NativeImage image = decode(Files.readAllBytes(file));
                if (image != null) {
                    Minecraft.getInstance().execute(() -> {
                        // A picture chosen meanwhile wins over the old one being read.
                        if (pending == null && !textureReady) pending = image;
                        else image.close();
                    });
                }
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("Could not read the stored inventory background", e);
            }
        }, "Alpaka Inventory Background");
        thread.setDaemon(true);
        thread.start();
    }

    /** Uploads a newly decoded picture; true once there is one to draw. */
    private static boolean ensureTexture() {
        NativeImage image = pending;
        if (image != null) {
            pending = null;
            textureWidth = image.getWidth();
            textureHeight = image.getHeight();
            Minecraft.getInstance().getTextureManager().register(TEXTURE_ID, new SmoothTexture(image));
            textureReady = true;
        } else if (!textureReady && !loadStarted) {
            startLoad();
        }
        return textureReady;
    }

    /**
     * Draws the picture over the whole screen, scaled to cover it and cropped to keep its aspect
     * ratio. False when there is nothing to draw yet, so the caller can fall back to the tint.
     */
    public static boolean render(GuiGraphicsExtractor graphics, int width, int height, float opacity) {
        if (!ensureTexture() || width <= 0 || height <= 0) return false;
        int alpha = Math.round(255.0f * Math.max(0.0f, Math.min(1.0f, opacity)));
        if (alpha == 0) return true;

        double screenAspect = (double) width / height;
        double imageAspect = (double) textureWidth / textureHeight;
        float u = 0.0f;
        float v = 0.0f;
        int srcW = textureWidth;
        int srcH = textureHeight;
        if (imageAspect > screenAspect) {
            srcW = Math.max(1, (int) Math.round(textureHeight * screenAspect));
            u = (textureWidth - srcW) / 2.0f;
        } else {
            srcH = Math.max(1, (int) Math.round(textureWidth / screenAspect));
            v = (textureHeight - srcH) / 2.0f;
        }
        int color = (alpha << 24) | 0x00FFFFFF;
        graphics.blit(RenderPipelines.GUI_TEXTURED, TEXTURE_ID, 0, 0, u, v, width, height,
                srcW, srcH, textureWidth, textureHeight, color);
        return true;
    }

    /** The picture with linear filtering, so a photo scaled to the screen looks smooth, not blocky. */
    private static final class SmoothTexture extends DynamicTexture {
        SmoothTexture(NativeImage image) {
            super(() -> "Alpaka inventory background", image);
            this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        }
    }
}

package net.alpaka.addons.features.inventorybackground;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Util;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.stb.STBImage;
import org.lwjgl.stb.STBImageResize;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Container Background's picture: one of the player's saved pictures, or the one a resource pack
 * brings, behind every container screen in place of vanilla's dark tint.
 *
 * Saved pictures are copies in their own config folder, so the background stays when the original
 * is moved or deleted, and pictures dropped into that folder by hand show up as well. Only the
 * picture in use is decoded and on the GPU; the others cost nothing but disk space. A resource pack
 * supplies one picture as {@code assets/alpaka/textures/gui/container_background.png}, and any
 * number of them in {@code assets/alpaka/container_backgrounds/}; each of those is its
 * own entry in the list.
 *
 * PNG and JPG are read with stb_image, which the game ships anyway; vanilla's own reader takes PNG
 * only. Picking and decoding run off the render thread, because the file dialog waits for the
 * player and a large photo takes a moment to decode.
 */
public final class InventoryBackground {
    private static final Logger LOGGER = LoggerFactory.getLogger("alpaka/inventory-background");
    private static final Identifier TEXTURE_ID = Identifier.fromNamespaceAndPath("alpaka", "inventory_background");
    /** Where a resource pack puts its picture. */
    public static final Identifier PACK_IMAGE = Identifier.fromNamespaceAndPath("alpaka", "textures/gui/container_background.png");
    /** Where a resource pack puts any number of pictures to choose from. */
    static final String PACK_FOLDER = "container_backgrounds";
    /** The stored choice that means the resource pack's picture rather than a saved one. */
    public static final String PACK_CHOICE = "@pack";
    /** Stored choices for the pictures in {@link #PACK_FOLDER} start with this, then the path inside it. */
    static final String PACK_FOLDER_CHOICE = PACK_CHOICE + ":";
    /** Larger pictures are scaled down to this on their longer side; more only costs video memory. */
    private static final int MAX_SIDE = 3840;
    /**
     * Pictures larger than this on a side, or in all, are not decoded: stb_image reads the whole
     * picture before it is scaled down, and a resource pack from a server could otherwise make it
     * take gigabytes.
     */
    static final int MAX_DECODE_SIDE = 16384;
    static final long MAX_DECODE_PIXELS = 64L * 1024 * 1024;
    /** Files larger than this are not read at all. */
    static final long MAX_FILE_BYTES = 64L * 1024 * 1024;
    /** How long the list of saved pictures is trusted before the folder is read again. */
    private static final long LIST_REFRESH_MS = 1000L;

    private static int textureWidth;
    private static int textureHeight;
    /** What the uploaded texture shows ("file:name" or "pack#generation#choice"), null before the first. */
    private static String textureKey;
    private static String loadingKey;
    private static String failedKey;
    /** Counts resource reloads, so a reload reads the pack's pictures again. */
    private static int packGeneration;
    /** The resource packs' pictures as stored choices: {@link #PACK_CHOICE} first if present, then the folder's. */
    private static List<String> packChoices = List.of();
    private static volatile boolean dialogOpen;

    private static volatile List<String> savedCache = List.of();
    /** When the list was read; 0 means it has to be read before it is used. */
    private static volatile long savedCacheTime;
    /** Goes up whenever the mod changes the folder, so a listing started before that is thrown away. */
    private static int savedGeneration;
    private static final AtomicBoolean savedListing = new AtomicBoolean();
    private static boolean releaseHookRegistered;

    private InventoryBackground() {}

    // ---- The saved pictures ---------------------------------------------------------------------

    /** The folder of saved pictures. */
    public static Path folder() {
        return FabricLoader.getInstance().getConfigDir().resolve("alpaka-backgrounds");
    }

    /** The first version kept one picture under this name; it moves into the folder. */
    private static Path oldSingleFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("alpaka-inventory-background.img");
    }

    static boolean isImageName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg");
    }

    /**
     * The saved pictures' file names, sorted. The folder is read right away only the first time and
     * after the mod itself changed it; after that, pictures added or removed by hand are picked up by
     * a listing in the background at most once a second, because this runs on the render thread for
     * every container frame and a slow or network drive must not hold up a frame.
     */
    public static List<String> savedImages() {
        if (savedCacheTime == 0L) {
            int generation;
            synchronized (InventoryBackground.class) {
                generation = savedGeneration;
            }
            storeSavedList(generation, listSavedFolder(true));
        } else if (System.currentTimeMillis() - savedCacheTime >= LIST_REFRESH_MS && savedListing.compareAndSet(false, true)) {
            int generation;
            synchronized (InventoryBackground.class) {
                generation = savedGeneration;
            }
            try {
                Util.ioPool().execute(() -> {
                    try {
                        storeSavedList(generation, listSavedFolder(false));
                    } finally {
                        savedListing.set(false);
                    }
                });
            } catch (RuntimeException e) {
                savedListing.set(false);
                LOGGER.warn("Could not list the saved backgrounds in the background", e);
            }
        }
        return savedCache;
    }

    private static synchronized void storeSavedList(int generation, List<String> names) {
        if (generation != savedGeneration) return;
        savedCache = names;
        savedCacheTime = System.currentTimeMillis();
    }

    /** Reads the folder. The old single file is only moved on the render thread, as it changes the config. */
    private static List<String> listSavedFolder(boolean migrate) {
        List<String> names = new ArrayList<>();
        try {
            if (migrate) migrateOldSingleFile();
            Path dir = folder();
            if (Files.isDirectory(dir)) {
                try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
                    for (Path file : files) {
                        String name = file.getFileName().toString();
                        if (isImageName(name) && Files.isRegularFile(file)) names.add(name);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            // Also without a config folder at all, as in the unit tests: then there is simply nothing saved.
            LOGGER.warn("Could not list the saved backgrounds", e);
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return List.copyOf(names);
    }

    private static synchronized void forgetSavedList() {
        savedGeneration++;
        savedCacheTime = 0L;
    }

    private static void migrateOldSingleFile() {
        Path old = oldSingleFile();
        if (!Files.isRegularFile(old)) return;
        String name = AlpakaConfig.instance.inventoryBackgroundFileName;
        if (name == null || !isImageName(name) || name.contains("/") || name.contains("\\")) name = "Background.png";
        try {
            Files.createDirectories(folder());
            Path target = uniqueTarget(name);
            Files.move(old, target);
            AlpakaConfig.instance.inventoryBackgroundFileName = target.getFileName().toString();
            AlpakaConfig.save();
        } catch (IOException e) {
            LOGGER.warn("Could not move the old inventory background into the folder", e);
        }
    }

    /** A free name in the folder: the file's own, or with " (2)", " (3)" and so on before the extension. */
    static Path uniqueTarget(String fileName) {
        Path dir = folder();
        Path target = dir.resolve(fileName);
        if (!Files.exists(target)) return target;
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : "";
        for (int i = 2; ; i++) {
            target = dir.resolve(base + " (" + i + ")" + ext);
            if (!Files.exists(target)) return target;
        }
    }

    // ---- Which picture is shown -----------------------------------------------------------------

    static boolean isPackChoice(String choice) {
        return choice != null && (choice.equals(PACK_CHOICE) || choice.startsWith(PACK_FOLDER_CHOICE));
    }

    /**
     * The picture in use: the stored choice if it still exists, else the first saved picture, else
     * the resource pack's. Returns a saved file name or a pack choice ({@link #PACK_CHOICE} or
     * {@link #PACK_FOLDER_CHOICE} plus a path).
     */
    public static String effectiveChoice() {
        return effectiveChoice(AlpakaConfig.instance.inventoryBackgroundFileName, savedImages(), packChoices);
    }

    static String effectiveChoice(String stored, List<String> saved, List<String> pack) {
        if (isPackChoice(stored)) {
            if (pack.contains(stored)) return stored;
            // A pack picture that is gone stays a pack choice: the pack's next picture, or none (the tint).
            return pack.isEmpty() ? PACK_CHOICE : pack.get(0);
        }
        if (stored != null && saved.contains(stored)) return stored;
        if (!saved.isEmpty()) return saved.get(0);
        return pack.isEmpty() ? PACK_CHOICE : pack.get(0);
    }

    /** The pack choices the list shows: the loaded ones, or a single placeholder when there are none. */
    private static List<String> listedPackChoices() {
        return packChoices.isEmpty() ? List.of(PACK_CHOICE) : packChoices;
    }

    /** What the list shows for a pack choice. */
    static String packChoiceName(String choice, boolean loaded) {
        if (!loaded) return "Resource Pack (None Loaded)";
        if (!choice.startsWith(PACK_FOLDER_CHOICE)) return "Resource Pack";
        String path = choice.substring(PACK_FOLDER_CHOICE.length());
        int dot = path.lastIndexOf('.');
        return "Pack: " + (dot > 0 ? path.substring(0, dot) : path);
    }

    /** The names for the config's list: the saved pictures, then the resource packs'. */
    public static String[] choiceNames() {
        List<String> saved = savedImages();
        List<String> pack = listedPackChoices();
        String[] names = new String[saved.size() + pack.size()];
        for (int i = 0; i < saved.size(); i++) names[i] = saved.get(i);
        for (int i = 0; i < pack.size(); i++) names[saved.size() + i] = packChoiceName(pack.get(i), !packChoices.isEmpty());
        return names;
    }

    /** The list position of the picture in use. */
    public static int choiceIndex() {
        List<String> saved = savedImages();
        String choice = effectiveChoice();
        if (!isPackChoice(choice)) return saved.indexOf(choice);
        return saved.size() + Math.max(0, listedPackChoices().indexOf(choice));
    }

    /** Picks the picture at a list position. */
    public static void choose(int index) {
        List<String> saved = savedImages();
        List<String> pack = listedPackChoices();
        String choice;
        if (index >= 0 && index < saved.size()) choice = saved.get(index);
        else if (index - saved.size() >= 0 && index - saved.size() < pack.size()) choice = pack.get(index - saved.size());
        else choice = PACK_CHOICE;
        AlpakaConfig.instance.inventoryBackgroundFileName = choice;
        AlpakaConfig.save();
    }

    /** The resource packs changed: list their pictures and read the one in use again. */
    public static void onResourcesReloaded(ResourceManager manager) {
        List<String> folder = new ArrayList<>();
        for (Identifier id : manager.listResources(PACK_FOLDER, id -> isImageName(id.getPath())).keySet()) {
            if (!"alpaka".equals(id.getNamespace())) continue;
            folder.add(PACK_FOLDER_CHOICE + id.getPath().substring(PACK_FOLDER.length() + 1));
        }
        folder.sort(String.CASE_INSENSITIVE_ORDER);
        List<String> choices = new ArrayList<>();
        if (manager.getResource(PACK_IMAGE).isPresent()) choices.add(PACK_CHOICE);
        choices.addAll(folder);
        packChoices = List.copyOf(choices);
        packGeneration++;
    }

    /** Where a pack choice's picture is in the resource packs. */
    static Identifier packImage(String choice) {
        if (!choice.startsWith(PACK_FOLDER_CHOICE)) return PACK_IMAGE;
        return Identifier.fromNamespaceAndPath("alpaka", PACK_FOLDER + "/" + choice.substring(PACK_FOLDER_CHOICE.length()));
    }

    private static String wantedKey() {
        String choice = effectiveChoice();
        return isPackChoice(choice) ? "pack#" + packGeneration + "#" + choice : "file:" + choice;
    }

    // ---- Adding, removing, the folder -----------------------------------------------------------

    /**
     * Opens the system's file dialog and, once a picture is picked, saves it and shows it.
     *
     * SDL shows the dialog without blocking (on the Mac as a sheet on the game window) and answers
     * through a callback, possibly on another thread. Called on the render thread, as SDL asks.
     */
    public static void addImage() {
        if (dialogOpen) return;
        dialogOpen = true;
        String[][] types = {{"Images (PNG, JPG)", "png;jpg;jpeg"}};
        // SDL reads the filters and the start folder until the callback has run, so they live off
        // the stack and are freed with it.
        List<ByteBuffer> strings = new ArrayList<>();
        SDL_DialogFileFilter.Buffer filters = SDL_DialogFileFilter.calloc(types.length);
        for (int i = 0; i < types.length; i++) {
            ByteBuffer name = MemoryUtil.memUTF8(types[i][0]);
            ByteBuffer pattern = MemoryUtil.memUTF8(types[i][1]);
            strings.add(name);
            strings.add(pattern);
            filters.get(i).name(name).pattern(pattern);
        }
        ByteBuffer start = MemoryUtil.memUTF8(System.getProperty("user.home") + java.io.File.separator);
        strings.add(start);
        SDL_DialogFileCallback[] callback = new SDL_DialogFileCallback[1];
        callback[0] = SDL_DialogFileCallback.create((userdata, fileList, filter) -> {
            String picked = null;
            if (fileList != MemoryUtil.NULL) {
                long first = MemoryUtil.memGetAddress(fileList);
                if (first != MemoryUtil.NULL) picked = MemoryUtil.memUTF8(first);
            }
            // The callback is still running, so its stub and the strings are freed afterwards.
            // schedule() always queues; execute() would run this at once when SDL calls back on the
            // render thread, as it does on the Mac, and free the stub while it is still on the stack.
            Minecraft.getInstance().schedule(() -> {
                callback[0].free();
                filters.free();
                strings.forEach(MemoryUtil::memFree);
            });
            if (picked == null) {
                dialogOpen = false;
                return;
            }
            Path source = Path.of(picked);
            Thread thread = new Thread(() -> {
                try {
                    useFile(source);
                } finally {
                    dialogOpen = false;
                }
            }, "Alpaka Inventory Background");
            thread.setDaemon(true);
            thread.start();
        });
        try {
            SDLDialog.SDL_ShowOpenFileDialog(callback[0], MemoryUtil.NULL,
                    Minecraft.getInstance().getWindow().handle(), filters, start, false);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("Could not open the file dialog", e);
            callback[0].free();
            filters.free();
            strings.forEach(MemoryUtil::memFree);
            dialogOpen = false;
            AlpakaNotifications.send("No File Dialog", "The file dialog could not be opened.");
        }
    }

    /** Reads, checks and saves the picked picture, then shows it; runs off the render thread. */
    private static void useFile(Path source) {
        try {
            NativeImage image = Files.size(source) > MAX_FILE_BYTES ? null : decode(Files.readAllBytes(source));
            if (image == null) {
                notifyOnMainThread("Image Not Loaded", "That file is not a PNG or JPG the game can read, or it is too large.");
                return;
            }
            String name = source.getFileName().toString();
            if (!isImageName(name)) name = name + ".png";
            Files.createDirectories(folder());
            Path target = uniqueTarget(name);
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            String saved = target.getFileName().toString();
            Minecraft.getInstance().execute(() -> {
                forgetSavedList();
                AlpakaConfig.instance.inventoryBackgroundFileName = saved;
                AlpakaConfig.instance.inventoryBackgroundEnabled = true;
                AlpakaConfig.save();
                onLoaded("file:" + saved, image);
                AlpakaNotifications.send("Background Added", saved);
            });
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            LOGGER.warn("Could not add the container background", e);
            notifyOnMainThread("Image Not Loaded", "The file could not be read.");
        }
    }

    /** Deletes the saved picture in use; the next one in the list takes its place. */
    public static void removeCurrent() {
        String choice = effectiveChoice();
        if (isPackChoice(choice)) {
            AlpakaNotifications.send("Nothing to Remove", "The resource pack's pictures go with the pack.");
            return;
        }
        List<String> saved = savedImages();
        int index = saved.indexOf(choice);
        try {
            Files.deleteIfExists(folder().resolve(choice));
        } catch (IOException e) {
            LOGGER.warn("Could not remove the container background {}", choice, e);
            AlpakaNotifications.send("Not Removed", "The file could not be deleted.");
            return;
        }
        forgetSavedList();
        List<String> left = savedImages();
        AlpakaConfig.instance.inventoryBackgroundFileName = left.isEmpty()
                ? effectiveChoice("", left, packChoices) : left.get(Math.max(0, Math.min(left.size() - 1, index)));
        AlpakaConfig.save();
        AlpakaNotifications.send("Background Removed", choice);
    }

    /** Opens the folder of saved pictures, so files can be added or sorted out by hand. */
    public static void openFolder() {
        try {
            Files.createDirectories(folder());
        } catch (IOException e) {
            LOGGER.warn("Could not create the backgrounds folder", e);
        }
        com.mojang.blaze3d.Blaze3D.openUri(folder().toUri());
    }

    private static void notifyOnMainThread(String title, String body) {
        Minecraft.getInstance().execute(() -> AlpakaNotifications.send(title, body));
    }

    // ---- Decoding -------------------------------------------------------------------------------

    /**
     * Reads a PNG or JPG into an image the game can upload, scaled down when it is larger than
     * {@link #MAX_SIDE}. Null when stb_image cannot read the bytes, or when the picture is too large
     * to decode safely ({@link #MAX_DECODE_SIDE}, {@link #MAX_DECODE_PIXELS}).
     */
    static NativeImage decode(byte[] bytes) {
        if (bytes.length > MAX_FILE_BYTES) return null;
        ByteBuffer encoded = MemoryUtil.memAlloc(Math.max(1, bytes.length));
        try {
            encoded.put(bytes).flip();
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer w = stack.mallocInt(1);
                IntBuffer h = stack.mallocInt(1);
                IntBuffer channels = stack.mallocInt(1);
                // The header alone says how large the picture is; check that before stb_image
                // allocates the whole of it.
                if (!STBImage.stbi_info_from_memory(encoded, w, h, channels)) return null;
                if (!decodable(w.get(0), h.get(0))) {
                    LOGGER.warn("Not reading a {}x{} container background: too large", w.get(0), h.get(0));
                    return null;
                }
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

    static boolean decodable(int width, int height) {
        return width > 0 && height > 0 && width <= MAX_DECODE_SIDE && height <= MAX_DECODE_SIDE
                && (long) width * height <= MAX_DECODE_PIXELS;
    }

    /** All of a stream, or null when it is larger than {@link #MAX_FILE_BYTES}. */
    private static byte[] readLimited(InputStream in) throws IOException {
        byte[] bytes = in.readNBytes((int) MAX_FILE_BYTES + 1);
        return bytes.length > MAX_FILE_BYTES ? null : bytes;
    }

    /** Reads the picture behind a key in the background; the result comes back to the render thread. */
    private static void startLoad(String key) {
        loadingKey = key;
        Resource packResource = null;
        Path file = null;
        if (key.startsWith("pack#")) {
            // The resource manager is asked here, on the render thread; reading and decoding move off it.
            String choice = key.substring(key.indexOf('#', "pack#".length()) + 1);
            Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(packImage(choice));
            if (resource.isEmpty()) {
                onLoaded(key, null);
                return;
            }
            packResource = resource.get();
        } else {
            file = folder().resolve(key.substring("file:".length()));
        }
        Resource pack = packResource;
        Path path = file;
        Thread thread = new Thread(() -> {
            NativeImage image = null;
            try {
                byte[] bytes;
                if (pack != null) {
                    try (InputStream in = pack.open()) {
                        bytes = readLimited(in);
                    }
                } else {
                    bytes = Files.size(path) > MAX_FILE_BYTES ? null : Files.readAllBytes(path);
                }
                if (bytes == null) LOGGER.warn("Not reading the container background {}: the file is too large", key);
                else image = decode(bytes);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                LOGGER.warn("Could not read the container background {}", key, e);
            }
            NativeImage result = image;
            Minecraft.getInstance().execute(() -> onLoaded(key, result));
        }, "Alpaka Inventory Background");
        thread.setDaemon(true);
        thread.start();
    }

    /** Uploads a decoded picture if it is still the one wanted; on the render thread. */
    private static void onLoaded(String key, NativeImage image) {
        if (key.equals(loadingKey)) loadingKey = null;
        if (image == null) {
            failedKey = key;
            return;
        }
        if (!AlpakaConfig.instance.inventoryBackgroundEnabled || !key.equals(wantedKey())) {
            image.close();
            return;
        }
        textureWidth = image.getWidth();
        textureHeight = image.getHeight();
        Minecraft.getInstance().getTextureManager().register(TEXTURE_ID, new SmoothTexture(image));
        textureKey = key;
        failedKey = null;
        if (!releaseHookRegistered) {
            releaseHookRegistered = true;
            // The picture can take tens of megabytes of video memory; switching the feature off
            // gives it back instead of keeping it for the rest of the session.
            ClientTickEvents.END_CLIENT_TICK.register(client -> {
                if (textureKey != null && !AlpakaConfig.instance.inventoryBackgroundEnabled) releaseTexture();
            });
        }
    }

    private static void releaseTexture() {
        Minecraft.getInstance().getTextureManager().release(TEXTURE_ID);
        textureKey = null;
        failedKey = null;
    }

    /**
     * True when the wanted picture is on the GPU. While another one loads, the last picture stays
     * up so a switch does not flash the tint; a picture that cannot be read gives the tint back.
     */
    private static boolean ensureTexture() {
        String wanted = wantedKey();
        if (wanted.equals(textureKey)) return true;
        if (wanted.equals(failedKey)) return false;
        if (!wanted.equals(loadingKey)) startLoad(wanted);
        return textureKey != null && !wanted.equals(failedKey);
    }

    // ---- Drawing --------------------------------------------------------------------------------

    /**
     * Draws the picture over the whole screen, scaled to cover it and cropped to keep its aspect
     * ratio. False when there is nothing to draw, so the caller can fall back to the tint.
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

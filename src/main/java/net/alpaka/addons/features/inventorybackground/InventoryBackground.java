package net.alpaka.addons.features.inventorybackground;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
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
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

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
 * only. Decoding and downscaling to the framebuffer's cover size run on a single background worker
 * thread, preloaded at startup and on choice/resource changes so opening the first inventory never
 * stalls on decoding or uploading. GPU uploads happen in 512 KB horizontal strips (matching
 * Minecraft's pooled Vulkan staging blocks) across ticks, and the CPU pixel buffer is freed as soon
 * as the last strip is on the GPU.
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
    /** How long the list of saved pictures is trusted before the folder is read again in the config menu. */
    private static final long LIST_REFRESH_MS = 1000L;
    /**
     * Upper bound for one upload strip: matches VulkanTransientMemory's 512 KB staging block size
     * so uploads stay inside pooled staging blocks instead of allocating one-off Vulkan buffers.
     */
    static final int STRIP_MAX_BYTES = 512 * 1024;
    /** Maximum number of strips uploaded in a single tick (~2 MB/tick, < 0.2 ms on modern GPUs). */
    private static final int MAX_STRIPS_PER_STEP = 4;
    /** Minimum spacing between upload steps so catch-up ticks in one frame do not upload back-to-back. */
    private static final long MIN_STEP_INTERVAL_NANOS = 10_000_000L;
    /** Re-decode for a larger window only when the desired size grows past this factor. */
    private static final double RESIZE_RELOAD_FACTOR = 1.15;

    private static final ExecutorService DECODER = createDecoderExecutor();
    private static final AtomicInteger loadGeneration = new AtomicInteger();

    private static int textureWidth;
    private static int textureHeight;
    private static int textureSourceWidth;
    private static int textureSourceHeight;
    private static int lastCheckedFbW;
    private static int lastCheckedFbH;
    /** What the uploaded texture shows ("file:name" or "pack#generation#choice"), null before the first. */
    private static String textureKey;
    private static String loadingKey;
    private static String failedKey;
    private static PendingUpload pendingUpload;
    /** The texture registered under {@link #TEXTURE_ID}, to free it once it is replaced. */
    private static TextureResources shownTexture;
    private static long lastUploadStepNanos;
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
    /** Goes up whenever the list is stored or forgotten, so the render path picks its choice again. */
    private static volatile int savedCacheGeneration;
    private static final AtomicBoolean savedListing = new AtomicBoolean();

    // Hot-path cache for wantedKeyForRender() so rendering allocates nothing and touches no disk.
    private static String cachedChoiceInput;
    private static int cachedChoicePackGen = -1;
    private static int cachedChoiceSavedGen = -1;
    private static String cachedWantedKey;

    private InventoryBackground() {}

    private static ExecutorService createDecoderExecutor() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                1, 1, 10L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                r -> {
                    Thread t = new Thread(r, "Alpaka Inventory Background");
                    t.setDaemon(true);
                    return t;
                });
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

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
     * a listing in the background at most once a second, so a slow or network drive never holds up
     * a frame.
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
        if (!names.equals(savedCache)) {
            savedCache = names;
            savedCacheGeneration++;
        }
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

    /**
     * Saved picture names without triggering periodic filesystem scans on the render thread.
     * Populated once on first access (typically during startup preload) or whenever the config UI
     * refreshes {@link #savedImages()}.
     */
    private static List<String> cachedSavedImages() {
        return savedCacheTime == 0L ? savedImages() : savedCache;
    }

    private static synchronized void forgetSavedList() {
        savedGeneration++;
        savedCacheTime = 0L;
        savedCacheGeneration++;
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
        if (AlpakaConfig.instance.inventoryBackgroundEnabled) preload();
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
        failedKey = null;
        if (AlpakaConfig.instance.inventoryBackgroundEnabled) preload();
    }

    /** Where a pack choice's picture is in the resource packs. */
    static Identifier packImage(String choice) {
        if (!choice.startsWith(PACK_FOLDER_CHOICE)) return PACK_IMAGE;
        return Identifier.fromNamespaceAndPath("alpaka", PACK_FOLDER + "/" + choice.substring(PACK_FOLDER_CHOICE.length()));
    }

    private static String wantedKeyForRender() {
        String stored = AlpakaConfig.instance.inventoryBackgroundFileName;
        if (savedCacheTime != 0L
                && cachedWantedKey != null
                && packGeneration == cachedChoicePackGen
                && savedCacheGeneration == cachedChoiceSavedGen
                && Objects.equals(stored, cachedChoiceInput)) {
            return cachedWantedKey;
        }
        String choice = effectiveChoice(stored, cachedSavedImages(), packChoices);
        String key = isPackChoice(choice) ? "pack#" + packGeneration + "#" + choice : "file:" + choice;
        cachedChoiceInput = stored;
        cachedChoicePackGen = packGeneration;
        cachedChoiceSavedGen = savedCacheGeneration;
        cachedWantedKey = key;
        return key;
    }

    /** Hooks startup preload and per-tick incremental GPU uploads into the client lifecycle. */
    public static void register() {
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> preload());
        ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
    }

    /**
     * Starts decoding and uploading the selected background ahead of time so the first container
     * screen opens with the texture already on the GPU. Safe to call from any thread or before the
     * client window exists.
     */
    public static void preload() {
        if (!AlpakaConfig.instance.inventoryBackgroundEnabled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null || mc.getTextureManager() == null) return;
        if (!mc.isSameThread()) {
            mc.execute(InventoryBackground::preload);
            return;
        }
        ensureTexture();
    }

    /** Releases the GPU texture and cancels any in-flight decode or upload when the feature is turned off. */
    public static void unload() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && !mc.isSameThread()) {
            mc.execute(InventoryBackground::unload);
            return;
        }
        loadGeneration.incrementAndGet();
        loadingKey = null;
        failedKey = null;
        cancelPendingUpload();
        releaseUploadedTexture();
    }

    private static void releaseUploadedTexture() {
        textureKey = null;
        textureWidth = 0;
        textureHeight = 0;
        textureSourceWidth = 0;
        textureSourceHeight = 0;
        lastCheckedFbW = 0;
        lastCheckedFbH = 0;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getTextureManager() != null) {
            mc.getTextureManager().release(TEXTURE_ID);
        }
        closeShownTexture();
    }

    /** Since 26.4 the texture manager does not free a texture it was handed, only forgets its name. */
    private static void closeShownTexture() {
        TextureResources shown = shownTexture;
        shownTexture = null;
        if (shown != null) shown.close();
    }

    /** Advances any incremental GPU upload and checks for window enlargement that warrants a sharper decode. */
    public static void tick() {
        if (!AlpakaConfig.instance.inventoryBackgroundEnabled) {
            if (textureKey != null || pendingUpload != null || loadingKey != null) unload();
            return;
        }
        if (pendingUpload != null) {
            long now = System.nanoTime();
            if (now - lastUploadStepNanos >= MIN_STEP_INTERVAL_NANOS) {
                stepPendingUpload();
            }
            return;
        }
        if (textureKey != null && loadingKey == null) {
            maybeReloadForWindowSize(wantedKeyForRender());
        }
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
        int[] fb = currentFramebufferSize();
        int maxSide = effectiveMaxSide();
        String[][] types = {{"Images (PNG, JPG)", "png;jpg;jpeg"}};
        // SDL reads the filters and the start folder until it calls back, so they live off the
        // stack and are freed then.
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
        // One dialog at a time (dialogOpen), so its details wait in fields for the callback.
        dialogFb = fb;
        dialogMaxSide = maxSide;
        dialogFilters = filters;
        dialogStrings = strings;
        try {
            SDLDialog.SDL_ShowOpenFileDialog(callback(), MemoryUtil.NULL,
                    Minecraft.getInstance().getWindow().handle(), filters, start, false);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("Could not open the file dialog", e);
            dialogFilters = null;
            dialogStrings = null;
            freeDialogMemory(filters, strings);
            dialogOpen = false;
            AlpakaNotifications.send("No File Dialog", "The file dialog could not be opened.");
        }
    }

    /** The open dialog's details, for its callback; see {@link #addImage}. */
    private static volatile int[] dialogFb;
    private static volatile int dialogMaxSide;
    private static volatile SDL_DialogFileFilter.Buffer dialogFilters;
    private static volatile List<ByteBuffer> dialogStrings;

    /**
     * The dialog's callback stub, made once and never freed. SDL may call back on a thread of its
     * own (Windows, Linux), and nothing tells when that thread has left the stub again; freeing it
     * after any guessed delay could pull it away under a thread still inside. A few hundred bytes
     * kept for the session are the safe price.
     */
    private static SDL_DialogFileCallback callback;

    private static synchronized SDL_DialogFileCallback callback() {
        if (callback == null) callback = SDL_DialogFileCallback.create((userdata, fileList, filter) -> onPicked(fileList));
        return callback;
    }

    private static void onPicked(long fileList) {
        String picked = null;
        if (fileList != MemoryUtil.NULL) {
            long first = MemoryUtil.memGetAddress(fileList);
            if (first != MemoryUtil.NULL) picked = MemoryUtil.memUTF8(first);
        }
        int[] fb = dialogFb;
        int maxSide = dialogMaxSide;
        // SDL reads the filters and the start folder only until it calls back. Taken out of the
        // fields now, before the next dialog may fill them, and freed on the render thread;
        // schedule() always queues, so not while this may still run there (the Mac).
        SDL_DialogFileFilter.Buffer filters = dialogFilters;
        List<ByteBuffer> strings = dialogStrings;
        dialogFilters = null;
        dialogStrings = null;
        Minecraft.getInstance().schedule(() -> freeDialogMemory(filters, strings));
        if (picked == null) {
            dialogOpen = false;
            return;
        }
        try {
            Path source = Path.of(picked);
            Thread thread = new Thread(() -> {
                try {
                    useFile(source, fb[0], fb[1], maxSide);
                } finally {
                    dialogOpen = false;
                }
            }, "Alpaka Inventory Background");
            thread.setDaemon(true);
            thread.start();
        } catch (RuntimeException | Error e) {
            // A path the platform's dialog hands back that Java can't use must not leave the
            // dialog counted as open: Add Image would do nothing for the rest of the session.
            dialogOpen = false;
            LOGGER.warn("Could not use the picked file {}", picked, e);
            notifyOnMainThread("Image Not Loaded", "The file could not be read.");
        }
    }

    private static void freeDialogMemory(SDL_DialogFileFilter.Buffer filters, List<ByteBuffer> strings) {
        if (filters != null) filters.free();
        if (strings != null) strings.forEach(MemoryUtil::memFree);
    }

    /** Reads, checks and saves the picked picture, then shows it; runs off the render thread. */
    private static void useFile(Path source, int targetFbW, int targetFbH, int maxSide) {
        try {
            DecodedImage image = Files.size(source) > MAX_FILE_BYTES ? null
                    : decodePixels(Files.readAllBytes(source), targetFbW, targetFbH, maxSide);
            if (image == null) {
                notifyOnMainThread("Image Not Loaded", "That file is not a PNG or JPG the game can read, or it is too large.");
                return;
            }
            String saved;
            try {
                String name = source.getFileName().toString();
                if (!isImageName(name)) name = name + ".png";
                Files.createDirectories(folder());
                Path target = uniqueTarget(name);
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                saved = target.getFileName().toString();
            } catch (IOException | RuntimeException e) {
                image.close();
                throw e;
            }
            Minecraft.getInstance().execute(() -> {
                forgetSavedList();
                AlpakaConfig.instance.inventoryBackgroundFileName = saved;
                AlpakaConfig.instance.inventoryBackgroundEnabled = true;
                AlpakaConfig.save();
                int gen = loadGeneration.incrementAndGet();
                loadingKey = null;
                onLoaded("file:" + saved, gen, targetFbW, targetFbH, image);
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
        if (AlpakaConfig.instance.inventoryBackgroundEnabled) preload();
        AlpakaNotifications.send("Background Removed", choice);
    }

    /** Opens the folder of saved pictures, so files can be added or sorted out by hand. */
    public static void openFolder() {
        try {
            Files.createDirectories(folder());
        } catch (IOException e) {
            LOGGER.warn("Could not create the backgrounds folder", e);
        }
        forgetSavedList();
        com.mojang.blaze3d.Blaze3D.openUri(folder().toUri());
    }

    private static void notifyOnMainThread(String title, String body) {
        Minecraft.getInstance().execute(() -> AlpakaNotifications.send(title, body));
    }

    // ---- Sizing & Decoding ----------------------------------------------------------------------

    /**
     * Computes the decoded pixel dimensions that preserve aspect ratio while fitting within
     * {@code maxSide} and covering {@code targetWidth x targetHeight} at 1:1 native resolution
     * without ever upscaling. Pass {@code 0} for target dimensions to cap by {@code maxSide} alone.
     */
    static int[] targetSize(int srcW, int srcH, int targetWidth, int targetHeight, int maxSide) {
        if (srcW <= 0 || srcH <= 0) return new int[]{0, 0};
        double scale = Math.min(1.0, (double) Math.max(1, maxSide) / Math.max(srcW, srcH));
        if (targetWidth > 0 && targetHeight > 0) {
            double coverScale = Math.max((double) targetWidth / srcW, (double) targetHeight / srcH);
            scale = Math.min(scale, coverScale);
        }
        int outW = Math.max(1, (int) Math.round(srcW * scale));
        int outH = Math.max(1, (int) Math.round(srcH * scale));
        return new int[]{outW, outH};
    }

    /** True when the window grew enough that re-decoding the source image would add visible detail. */
    static boolean needsSharperTexture(int sourceWidth, int sourceHeight,
            int currentWidth, int currentHeight, int targetWidth, int targetHeight, int maxSide) {
        if (sourceWidth <= 0 || sourceHeight <= 0 || currentWidth <= 0 || currentHeight <= 0) return false;
        if (targetWidth <= 0 || targetHeight <= 0) return false;
        int[] desired = targetSize(sourceWidth, sourceHeight, targetWidth, targetHeight, maxSide);
        return desired[0] > currentWidth * RESIZE_RELOAD_FACTOR
                || desired[1] > currentHeight * RESIZE_RELOAD_FACTOR;
    }

    /** Number of full-width RGBA rows that fit inside one {@link #STRIP_MAX_BYTES} staging block. */
    static int rowsPerStrip(int width, int height) {
        if (width <= 0 || height <= 0) return 0;
        int rowBytes = width * 4;
        return Math.min(height, Math.max(1, STRIP_MAX_BYTES / rowBytes));
    }

    private static int[] currentFramebufferSize() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return new int[]{0, 0};
        Window window = mc.getWindow();
        if (window == null) return new int[]{0, 0};
        return new int[]{Math.max(0, window.getWidth()), Math.max(0, window.getHeight())};
    }

    private static int effectiveMaxSide() {
        int max = MAX_SIDE;
        try {
            GpuDevice device = RenderSystem.getDevice();
            if (device != null) {
                max = Math.min(max, device.getDeviceInfo().limits().maxTextureSize());
            }
        } catch (RuntimeException ignored) {
            // Headless tests have no initialized RenderSystem device.
        }
        return Math.max(1, max);
    }

    /**
     * Reads a PNG or JPG into an off-heap RGBA buffer sized for the viewport, adopting stb_image's
     * allocation directly when no resize is needed. Null when stb_image cannot read the bytes, or
     * when the picture is too large to decode safely ({@link #MAX_DECODE_SIDE}, {@link #MAX_DECODE_PIXELS}).
     */
    static DecodedImage decodePixels(byte[] bytes, int targetWidth, int targetHeight, int maxSide) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_FILE_BYTES) return null;
        ByteBuffer encoded = MemoryUtil.memAlloc(bytes.length);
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
                boolean adopted = false;
                try {
                    int srcW = w.get(0);
                    int srcH = h.get(0);
                    if (srcW <= 0 || srcH <= 0) return null;
                    int[] size = targetSize(srcW, srcH, targetWidth, targetHeight, maxSide);
                    int outW = size[0];
                    int outH = size[1];
                    if (outW == srcW && outH == srcH) {
                        adopted = true;
                        return new DecodedImage(MemoryUtil.memAddress(pixels), outW, outH, srcW, srcH, true);
                    }
                    long byteCount = (long) outW * outH * 4L;
                    if (byteCount <= 0L || byteCount > Integer.MAX_VALUE) return null;
                    long outAddr = MemoryUtil.nmemAlloc(byteCount);
                    if (outAddr == 0L) return null;
                    try {
                        ByteBuffer out = MemoryUtil.memByteBuffer(outAddr, (int) byteCount);
                        if (STBImageResize.stbir_resize_uint8_linear(pixels, srcW, srcH, 0,
                                out, outW, outH, 0, STBImageResize.STBIR_RGBA) == null) {
                            MemoryUtil.nmemFree(outAddr);
                            return null;
                        }
                        return new DecodedImage(outAddr, outW, outH, srcW, srcH, false);
                    } catch (RuntimeException e) {
                        MemoryUtil.nmemFree(outAddr);
                        throw e;
                    }
                } finally {
                    if (!adopted) STBImage.stbi_image_free(pixels);
                }
            }
        } finally {
            MemoryUtil.memFree(encoded);
        }
    }

    /**
     * Reads a PNG or JPG into an image the game can upload, scaled down when it is larger than
     * {@link #MAX_SIDE}. Null when stb_image cannot read the bytes, or when the picture is too large
     * to decode safely ({@link #MAX_DECODE_SIDE}, {@link #MAX_DECODE_PIXELS}).
     */
    static NativeImage decode(byte[] bytes) {
        try (DecodedImage decoded = decodePixels(bytes, 0, 0, MAX_SIDE)) {
            if (decoded == null) return null;
            NativeImage image = new NativeImage(NativeImage.Format.RGBA, decoded.width, decoded.height, false);
            MemoryUtil.memCopy(decoded.address, image.getPointer(), (long) decoded.width * decoded.height * 4L);
            return image;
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
        int gen = loadGeneration.incrementAndGet();
        if (pendingUpload != null && !key.equals(pendingUpload.key)) {
            cancelPendingUpload();
        }
        int[] fb = currentFramebufferSize();
        int targetFbW = fb[0];
        int targetFbH = fb[1];
        int maxSide = effectiveMaxSide();
        Resource packResource = null;
        Path file = null;
        if (key.startsWith("pack#")) {
            // The resource manager is asked here, on the render thread; reading and decoding move off it.
            String choice = key.substring(key.indexOf('#', "pack#".length()) + 1);
            Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(packImage(choice));
            if (resource.isEmpty()) {
                onLoaded(key, gen, targetFbW, targetFbH, null);
                return;
            }
            packResource = resource.get();
        } else {
            file = folder().resolve(key.substring("file:".length()));
        }
        Resource pack = packResource;
        Path path = file;
        DECODER.execute(() -> {
            if (gen != loadGeneration.get()) return;
            DecodedImage image = null;
            try {
                byte[] encoded;
                if (pack != null) {
                    try (InputStream in = pack.open()) {
                        encoded = readLimited(in);
                    }
                } else {
                    encoded = Files.size(path) > MAX_FILE_BYTES ? null : Files.readAllBytes(path);
                }
                if (gen != loadGeneration.get()) return;
                if (encoded == null) LOGGER.warn("Not reading the container background {}: the file is too large", key);
                else image = decodePixels(encoded, targetFbW, targetFbH, maxSide);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                LOGGER.warn("Could not read the container background {}", key, e);
            }
            if (gen != loadGeneration.get()) {
                if (image != null) image.close();
                return;
            }
            DecodedImage result = image;
            Minecraft.getInstance().execute(() -> onLoaded(key, gen, targetFbW, targetFbH, result));
        });
    }

    /** Starts uploading a decoded picture if it is still the one wanted; on the render thread. */
    private static void onLoaded(String key, int gen, int targetFbW, int targetFbH, DecodedImage image) {
        if (key.equals(loadingKey) && gen == loadGeneration.get()) loadingKey = null;
        if (image == null) {
            if (gen == loadGeneration.get()) {
                failedKey = key;
                if (textureKey != null && !key.equals(textureKey) && key.equals(wantedKeyForRender())) {
                    releaseUploadedTexture();
                }
            }
            return;
        }
        if (gen != loadGeneration.get()
                || !AlpakaConfig.instance.inventoryBackgroundEnabled
                || !key.equals(wantedKeyForRender())) {
            image.close();
            return;
        }
        cancelPendingUpload();
        TextureResources texture;
        try {
            texture = createTexture(image.width, image.height);
        } catch (RuntimeException e) {
            image.close();
            failedKey = key;
            LOGGER.warn("Could not allocate GPU texture for container background {}", key, e);
            return;
        }
        pendingUpload = new PendingUpload(key, image, texture, targetFbW, targetFbH);
        stepPendingUpload();
    }

    private static void stepPendingUpload() {
        PendingUpload upload = pendingUpload;
        if (upload == null) return;
        if (!AlpakaConfig.instance.inventoryBackgroundEnabled || !upload.key.equals(wantedKeyForRender())) {
            cancelPendingUpload();
            return;
        }
        lastUploadStepNanos = System.nanoTime();
        try {
            CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
            GpuTexture gpuTexture = upload.texture.texture();
            int width = upload.image.width;
            int height = upload.image.height;
            int stripRows = rowsPerStrip(width, height);
            for (int strip = 0; strip < MAX_STRIPS_PER_STEP && upload.nextRow < height; strip++) {
                int y = upload.nextRow;
                int h = Math.min(stripRows, height - y);
                encoder.writeToTexture(gpuTexture, upload.image.rowSlice(y, h), 0, 0, 0, y, width, h);
                upload.nextRow += h;
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Could not upload container background {}", upload.key, e);
            failedKey = upload.key;
            cancelPendingUpload();
            return;
        }
        if (upload.nextRow >= upload.image.height) {
            pendingUpload = null;
            int w = upload.image.width;
            int h = upload.image.height;
            int srcW = upload.image.sourceWidth;
            int srcH = upload.image.sourceHeight;
            upload.image.close();
            textureWidth = w;
            textureHeight = h;
            textureSourceWidth = srcW;
            textureSourceHeight = srcH;
            lastCheckedFbW = upload.targetFbW;
            lastCheckedFbH = upload.targetFbH;
            Minecraft.getInstance().getTextureManager().registerProvider(TEXTURE_ID, new ExternalTextureProvider(upload.texture));
            closeShownTexture();
            shownTexture = upload.texture;
            textureKey = upload.key;
            failedKey = null;
        }
    }

    private static void cancelPendingUpload() {
        PendingUpload upload = pendingUpload;
        if (upload != null) {
            pendingUpload = null;
            upload.abort();
        }
    }

    private static void maybeReloadForWindowSize(String wanted) {
        if (!wanted.equals(textureKey) || textureSourceWidth <= 0 || textureSourceHeight <= 0) return;
        int[] fb = currentFramebufferSize();
        int fbW = fb[0];
        int fbH = fb[1];
        if (fbW <= 0 || fbH <= 0 || (fbW == lastCheckedFbW && fbH == lastCheckedFbH)) return;
        lastCheckedFbW = fbW;
        lastCheckedFbH = fbH;
        if (needsSharperTexture(textureSourceWidth, textureSourceHeight,
                textureWidth, textureHeight, fbW, fbH, effectiveMaxSide())) {
            startLoad(wanted);
        }
    }

    /**
     * True when the wanted picture is on the GPU. While another one loads, the last picture stays
     * up so a switch does not flash the tint; a picture that cannot be read gives the tint back.
     */
    private static boolean ensureTexture() {
        String wanted = wantedKeyForRender();
        if (wanted.equals(textureKey)) {
            if (loadingKey == null && pendingUpload == null) {
                maybeReloadForWindowSize(wanted);
            }
            return true;
        }
        if (wanted.equals(failedKey)) return false;
        if (pendingUpload != null && wanted.equals(pendingUpload.key)) {
            return textureKey != null;
        }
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
        graphics.blit(GuiPipeline.TEXTURED, TEXTURE_ID, 0, 0, u, v, width, height,
                srcW, srcH, textureWidth, textureHeight, color);
        return true;
    }

    /** Off-heap RGBA pixels awaiting GPU upload; freed as soon as the last strip is copied. */
    static final class DecodedImage implements AutoCloseable {
        final int width;
        final int height;
        final int sourceWidth;
        final int sourceHeight;
        final boolean stbOwned;
        private long address;

        DecodedImage(long address, int width, int height, int sourceWidth, int sourceHeight, boolean stbOwned) {
            this.address = address;
            this.width = width;
            this.height = height;
            this.sourceWidth = sourceWidth;
            this.sourceHeight = sourceHeight;
            this.stbOwned = stbOwned;
        }

        ByteBuffer rowSlice(int startRow, int rowCount) {
            if (address == 0L) throw new IllegalStateException("Decoded image already closed");
            int rowBytes = width * 4;
            long offset = (long) startRow * rowBytes;
            int len = rowCount * rowBytes;
            return MemoryUtil.memByteBuffer(address + offset, len);
        }

        @Override
        public void close() {
            if (address != 0L) {
                long ptr = address;
                address = 0L;
                if (stbOwned) STBImage.nstbi_image_free(ptr);
                else MemoryUtil.nmemFree(ptr);
            }
        }
    }

    /** Tracks an in-progress multi-tick strip upload so a half-uploaded texture is never shown. */
    private static final class PendingUpload {
        final String key;
        final DecodedImage image;
        final TextureResources texture;
        final int targetFbW;
        final int targetFbH;
        int nextRow;

        PendingUpload(String key, DecodedImage image, TextureResources texture, int targetFbW, int targetFbH) {
            this.key = key;
            this.image = image;
            this.texture = texture;
            this.targetFbW = targetFbW;
            this.targetFbH = targetFbH;
        }

        void abort() {
            image.close();
            texture.close();
        }
    }

    /** GPU-only texture with linear filtering and clamp-to-edge sampling; nothing of it stays in memory. */
    private static TextureResources createTexture(int width, int height) {
        GpuDevice device = RenderSystem.getDevice();
        GpuTexture texture = device.createTexture(
                () -> "Alpaka inventory background",
                GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM,
                width, height, 1, 1);
        try {
            return new TextureResources(texture, device.createTextureView(texture),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        } catch (RuntimeException e) {
            texture.close();
            throw e;
        }
    }
}

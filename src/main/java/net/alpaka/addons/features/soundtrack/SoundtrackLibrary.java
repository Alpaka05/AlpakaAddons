package net.alpaka.addons.features.soundtrack;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Local OGG library for Island Soundtrack: discovers and validates drop-in files in
 * {@code <config>/alpaka-soundtracks/}, validates imported OGG Vorbis files (including OpenAL
 * mono/stereo checks), and bridges local {@link Path} streams into Minecraft's
 * {@code SoundBufferLibrary}.
 */
public final class SoundtrackLibrary {
    private static final Logger LOGGER = LoggerFactory.getLogger("alpaka/soundtrack");

    /** Override value meaning "silence this island / boss / zone". */
    public static final String VALUE_MUTED = "@muted";
    /** Override value meaning "use the built-in track even if a drop-in .ogg exists". */
    public static final String VALUE_BUILTIN = "@builtin";
    /** Prefix for custom zone override keys in {@link AlpakaConfig#islandSoundtrackOverrides}. */
    public static final String ZONE_KEY_PREFIX = "zone:";

    /** Path prefix inside {@code SoundBufferLibrary#getStream} handled by this library. */
    public static final String LOCAL_STREAM_PATH_PREFIX = "sounds/soundtrack_local/";
    /** Sound location prefix passed to {@code Sound}'s constructor (Sound.getPath prepends sounds/ and .ogg). */
    static final String LOCAL_SOUND_PREFIX = "soundtrack_local/";

    /** Refuse absurdly huge files so a mis-selected video or archive cannot stall decoding. */
    static final long MAX_OGG_BYTES = 128L * 1024 * 1024;
    /** How often the folder is re-scanned asynchronously in the background. */
    private static final long FOLDER_REFRESH_MS = 2000L;

    public record LocalHandle(Identifier soundLocation, Identifier streamPath) {}

    private static final class LocalTicket {
        final Path path;
        boolean cancelled;
        boolean failed;
        AudioStream openedStream;

        LocalTicket(Path path) {
            this.path = path;
        }

        synchronized boolean isCancelled() {
            return cancelled;
        }

        synchronized boolean hasFailed() {
            return failed;
        }

        synchronized void markFailed() {
            failed = true;
        }

        /** Atomically attaches {@code stream} unless already cancelled; returns false if cancelled. */
        synchronized boolean attachIfAlive(AudioStream stream) {
            if (cancelled) return false;
            this.openedStream = stream;
            return true;
        }

        void cancel() {
            AudioStream toClose;
            synchronized (this) {
                cancelled = true;
                toClose = openedStream;
                openedStream = null;
            }
            if (toClose != null) {
                // Close off the client thread so a concurrent EOF reopen on the audio thread never stalls a frame.
                Util.nonCriticalIoPool().execute(() -> {
                    try {
                        toClose.close();
                    } catch (IOException ignored) {}
                });
            }
        }
    }

    private record ValidationStamp(long size, long mtimeMs, String error) {}

    private record FolderSnapshot(
            List<String> validFiles,
            Map<String, String> lowerToActual,
            Map<String, String> invalidReasons
    ) {
        static final FolderSnapshot EMPTY = new FolderSnapshot(List.of(), Map.of(), Map.of());
    }

    /** Active local-stream tokens handed to Minecraft's SoundEngine, mapped to their ticket. */
    private static final ConcurrentHashMap<Identifier, LocalTicket> LOCAL_STREAM_HANDLES = new ConcurrentHashMap<>();
    private static final AtomicInteger NEXT_HANDLE_ID = new AtomicInteger();

    /** Cached validation verdicts keyed by absolute path, invalidated when size or mtime changes. */
    private static final ConcurrentHashMap<Path, ValidationStamp> VALIDATION_CACHE = new ConcurrentHashMap<>();

    private static volatile FolderSnapshot snapshot = FolderSnapshot.EMPTY;
    private static volatile long snapshotTimeMs = 0L;
    private static final AtomicBoolean scanning = new AtomicBoolean();
    private static volatile boolean dialogOpen = false;

    /** Test hook: overrides the default config folder when non-null. */
    private static volatile Path folderOverride = null;

    private SoundtrackLibrary() {}

    public static Path folder() {
        Path override = folderOverride;
        if (override != null) return override;
        return FabricLoader.getInstance().getConfigDir().resolve("alpaka-soundtracks");
    }

    static void setFolderOverrideForTest(Path path) {
        folderOverride = path;
        invalidateCache();
    }

    public static void invalidateCache() {
        snapshotTimeMs = 0L;
        snapshot = FolderSnapshot.EMPTY;
        VALIDATION_CACHE.clear();
    }

    /** Forces an immediate synchronous scan (used by /alpakasoundtrack reload, import, and tests). */
    public static List<String> rescanNow() {
        FolderSnapshot fresh = scanFolder(folder());
        snapshot = fresh;
        snapshotTimeMs = System.currentTimeMillis();
        return fresh.validFiles();
    }

    /** Returns the cached list of valid local .ogg filenames and refreshes asynchronously when stale. */
    public static List<String> availableFiles() {
        long now = System.currentTimeMillis();
        if (snapshotTimeMs == 0L || now - snapshotTimeMs >= FOLDER_REFRESH_MS) {
            if (scanning.compareAndSet(false, true)) {
                Path dir = folder();
                try {
                    Util.ioPool().execute(() -> {
                        try {
                            snapshot = scanFolder(dir);
                            snapshotTimeMs = System.currentTimeMillis();
                        } finally {
                            scanning.set(false);
                        }
                    });
                } catch (RuntimeException e) {
                    scanning.set(false);
                    LOGGER.warn("Could not scan soundtracks folder in background", e);
                }
            }
        }
        return snapshot.validFiles();
    }

    /**
     * Returns the validation error for a broken drop-in or assigned filename, or {@code null} if
     * the file is valid or absent.
     */
    public static String invalidReasonForFile(String fileName) {
        if (fileName == null || fileName.isBlank()) return null;
        availableFiles();
        return snapshot.invalidReasons().get(fileName.toLowerCase(Locale.ROOT));
    }

    /** Returns the validation error for a broken drop-in {@code <stem>.ogg}, or {@code null}. */
    public static String invalidReasonForDropIn(String stem) {
        if (stem == null || stem.isBlank()) return null;
        return invalidReasonForFile(stem + ".ogg");
    }

    /** Lists drop-in zone files ({@code zone_*.ogg}) discovered in the soundtracks folder. */
    public static List<String> dropInZoneFiles() {
        List<String> out = new ArrayList<>();
        for (String name : availableFiles()) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.startsWith("zone_") && lower.endsWith(".ogg") && lower.length() > "zone_.ogg".length()) {
                out.add(name);
            }
        }
        return out;
    }

    /** Looks up a validated filename in the folder (case-insensitive) safely inside {@link #folder()}. */
    public static Path resolveExistingFile(String fileName) {
        if (!isSafeOggFileName(fileName)) return null;
        availableFiles(); // trigger background refresh if stale
        String actual = snapshot.lowerToActual().get(fileName.toLowerCase(Locale.ROOT));
        if (actual == null) return null;
        return safeResolve(folder(), actual);
    }

    /** Looks up a validated drop-in file matching {@code <stem>.ogg} (case-insensitive). */
    public static Path resolveDropIn(String stem) {
        if (stem == null || stem.isBlank()) return null;
        return resolveExistingFile(stem + ".ogg");
    }

    public static boolean isSafeOggFileName(String name) {
        if (name == null || name.isBlank()) return false;
        if (name.contains("/") || name.contains("\\") || name.contains("..")) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".ogg") && lower.length() > 4;
    }

    static Path safeResolve(Path dir, String fileName) {
        if (!isSafeOggFileName(fileName)) return null;
        Path normalizedDir = dir.toAbsolutePath().normalize();
        Path resolved = normalizedDir.resolve(fileName).normalize();
        if (!resolved.startsWith(normalizedDir) || resolved.equals(normalizedDir)) return null;
        return resolved;
    }

    private static FolderSnapshot scanFolder(Path dir) {
        List<String> valid = new ArrayList<>();
        Map<String, String> byLower = new HashMap<>();
        Map<String, String> invalid = new HashMap<>();
        try {
            if (Files.isDirectory(dir)) {
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
                    for (Path entry : stream) {
                        String name = entry.getFileName().toString();
                        if (!isSafeOggFileName(name) || !Files.isRegularFile(entry)) continue;
                        String error = validateCached(entry);
                        String lower = name.toLowerCase(Locale.ROOT);
                        if (error == null) {
                            valid.add(name);
                            byLower.putIfAbsent(lower, name);
                        } else {
                            invalid.putIfAbsent(lower, error);
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not list soundtracks folder {}", dir, e);
        }
        valid.sort(String.CASE_INSENSITIVE_ORDER);
        return new FolderSnapshot(List.copyOf(valid), Collections.unmodifiableMap(byLower), Collections.unmodifiableMap(invalid));
    }

    private static String validateCached(Path path) {
        Path norm = path.toAbsolutePath().normalize();
        try {
            long size = Files.size(norm);
            long mtime = Files.getLastModifiedTime(norm).toMillis();
            ValidationStamp cached = VALIDATION_CACHE.get(norm);
            if (cached != null && cached.size() == size && cached.mtimeMs() == mtime) {
                return cached.error();
            }
            String err = validateOggFile(norm);
            VALIDATION_CACHE.put(norm, new ValidationStamp(size, mtime, err));
            return err;
        } catch (IOException e) {
            return "File could not be read.";
        }
    }

    /** OpenAL in Minecraft only plays 1-channel (mono) or 2-channel (stereo) PCM streams. */
    static boolean isSupportedFormat(AudioFormat format) {
        if (format == null) return false;
        int channels = format.getChannels();
        return (channels == 1 || channels == 2) && format.getSampleRate() > 0.0f;
    }

    /**
     * Checks that a file is a readable mono or stereo OGG Vorbis audio file (not too large, valid
     * {@code OggS} capture pattern, supported OpenAL channel count, and JOrbis decodes a sample).
     */
    public static String validateOggFile(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return "File does not exist.";
        }
        try {
            long size = Files.size(path);
            if (size < 64) return "File is too small to be a valid OGG Vorbis track.";
            if (size > MAX_OGG_BYTES) return "File is larger than 128 MB.";
            byte[] header = new byte[4];
            try (InputStream in = Files.newInputStream(path)) {
                int read = in.readNBytes(header, 0, 4);
                if (read < 4 || header[0] != 'O' || header[1] != 'g' || header[2] != 'g' || header[3] != 'S') {
                    return "File is not an OGG container (expected OggS header).";
                }
            }
            try (InputStream in = new BufferedInputStream(Files.newInputStream(path), 16 * 1024);
                 JOrbisAudioStream stream = new JOrbisAudioStream(in)) {
                AudioFormat format = stream.getFormat();
                if (format == null) {
                    return "OGG file has no readable Vorbis audio stream.";
                }
                if (!isSupportedFormat(format)) {
                    return "Only mono or stereo OGG Vorbis files are supported (" + format.getChannels() + " channels).";
                }
                ByteBuffer chunk = stream.read(4096);
                if (chunk == null || !chunk.hasRemaining()) {
                    return "OGG Vorbis stream contains no audio samples.";
                }
            }
            return null;
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("OGG validation failed for {}", path, e);
            return "File is not a supported OGG Vorbis track (Opus/MP3/WAV are not supported).";
        }
    }

    /** Registers a local file path for streaming and returns both the Sound location and stream path. */
    public static LocalHandle registerLocalSoundLocation(Path path) {
        int token = NEXT_HANDLE_ID.incrementAndGet();
        Identifier soundLoc = Identifier.fromNamespaceAndPath("alpaka", LOCAL_SOUND_PREFIX + "t" + token);
        Identifier streamPath = Identifier.fromNamespaceAndPath("alpaka", LOCAL_STREAM_PATH_PREFIX + "t" + token + ".ogg");
        LOCAL_STREAM_HANDLES.put(streamPath, new LocalTicket(path.toAbsolutePath().normalize()));
        if (LOCAL_STREAM_HANDLES.size() > 64) {
            pruneOldHandles(token - 16);
        }
        return new LocalHandle(soundLoc, streamPath);
    }

    /** Cancels a registered local handle so a late async stream load closes cleanly without leaking FDs. */
    static void cancelLocalHandle(Identifier streamPath) {
        if (streamPath == null) return;
        LocalTicket ticket = LOCAL_STREAM_HANDLES.remove(streamPath);
        if (ticket != null) {
            ticket.cancel();
        }
    }

    private static void pruneOldHandles(int minKeepToken) {
        LOCAL_STREAM_HANDLES.entrySet().removeIf(entry -> {
            String p = entry.getKey().getPath();
            int idx = p.lastIndexOf("/t");
            int dot = p.lastIndexOf('.');
            if (idx < 0 || dot <= idx + 2) return true;
            try {
                if (Integer.parseInt(p.substring(idx + 2, dot)) < minKeepToken) {
                    entry.getValue().cancel();
                    return true;
                }
                return false;
            } catch (NumberFormatException e) {
                return true;
            }
        });
    }

    /** Whether the async stream load for {@code streamPath} failed after play() started. */
    static boolean hasLocalHandleFailed(Identifier streamPath) {
        if (streamPath == null) return false;
        LocalTicket ticket = LOCAL_STREAM_HANDLES.get(streamPath);
        return ticket != null && ticket.hasFailed();
    }

    /**
     * Called by {@code SoundBufferLibraryMixin} before vanilla opens a resource pack stream.
     * Returns {@code null} for every normal Minecraft/mod sound so vanilla runs untouched.
     */
    public static CompletableFuture<AudioStream> resolveLocalStream(Identifier location, boolean looping) {
        if (location == null || !"alpaka".equals(location.getNamespace())) return null;
        if (!location.getPath().startsWith(LOCAL_STREAM_PATH_PREFIX)) return null;
        LocalTicket ticket = LOCAL_STREAM_HANDLES.get(location);
        if (ticket == null || ticket.isCancelled()) {
            return CompletableFuture.failedFuture(new IOException("Cancelled or unknown local soundtrack handle: " + location));
        }
        return CompletableFuture.supplyAsync(() -> {
            if (ticket.isCancelled()) {
                throw new CompletionException(new IOException("Local soundtrack stopped before stream opened"));
            }
            try {
                LoopingFileAudioStream stream = new LoopingFileAudioStream(ticket.path, looping);
                if (!ticket.attachIfAlive(stream)) {
                    stream.close();
                    throw new CompletionException(new IOException("Local soundtrack stopped while opening"));
                }
                return stream;
            } catch (IOException | RuntimeException e) {
                ticket.markFailed();
                if (e instanceof CompletionException ce) throw ce;
                throw new CompletionException(e);
            }
        }, Util.nonCriticalIoPool());
    }

    /** Opens the native OS file picker to pick an {@code .ogg} file and assign it to {@code overrideKey}. */
    public static void pickOggFor(String overrideKey, String label, Consumer<String> onAssigned) {
        if (dialogOpen) return;
        dialogOpen = true;

        List<ByteBuffer> strings = new ArrayList<>();
        ByteBuffer filterName = MemoryUtil.memUTF8("Ogg Vorbis Audio");
        ByteBuffer filterPattern = MemoryUtil.memUTF8("ogg");
        strings.add(filterName);
        strings.add(filterPattern);

        SDL_DialogFileFilter.Buffer filters = SDL_DialogFileFilter.calloc(1);
        filters.get(0).name(filterName).pattern(filterPattern);

        // Allocate startDir off-stack: SDL reads the pointer asynchronously until the callback runs,
        // so LWJGL's CharSequence/MemoryStack overload would leave a dangling pointer.
        ByteBuffer startBuf = null;
        try {
            Path dir = folder();
            if (Files.isDirectory(dir)) {
                startBuf = MemoryUtil.memUTF8(dir.toAbsolutePath() + File.separator);
                strings.add(startBuf);
            }
        } catch (RuntimeException ignored) {}

        SDL_DialogFileCallback[] callback = new SDL_DialogFileCallback[1];
        callback[0] = SDL_DialogFileCallback.create((userdata, filelist, filter) -> {
            boolean dialogError = filelist == MemoryUtil.NULL;
            String picked = null;
            if (!dialogError) {
                long first = MemoryUtil.memGetAddress(filelist);
                if (first != MemoryUtil.NULL) {
                    picked = MemoryUtil.memUTF8(first);
                }
            }
            // Defer freeing off the active callback stack (macOS/Apple Silicon invokes callbacks
            // on the main thread, so freeing callback[0] synchronously here is a native UAF).
            Minecraft.getInstance().schedule(() -> {
                callback[0].free();
                filters.free();
                strings.forEach(MemoryUtil::memFree);
            });

            if (dialogError) {
                dialogOpen = false;
                Minecraft.getInstance().execute(() -> AlpakaNotifications.send(
                        "File Picker Error", "Could not read selection from the OS file dialog."));
                return;
            }
            if (picked == null || picked.isBlank()) {
                dialogOpen = false;
                return;
            }
            String chosen = picked;
            Thread worker = new Thread(() -> {
                try {
                    Path source = Path.of(chosen);
                    importPickedFile(source, overrideKey, label, onAssigned);
                } catch (RuntimeException e) {
                    LOGGER.warn("Invalid picked path {}", chosen, e);
                    Minecraft.getInstance().execute(() -> AlpakaNotifications.send("Import Failed", "Selected path could not be opened."));
                } finally {
                    dialogOpen = false;
                }
            }, "Alpaka Soundtrack Import");
            worker.setDaemon(true);
            worker.start();
        });

        try {
            SDLDialog.SDL_ShowOpenFileDialog(callback[0], MemoryUtil.NULL,
                    Minecraft.getInstance().getWindow().handle(), filters, startBuf, false);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("Could not open soundtrack file dialog", e);
            callback[0].free();
            filters.free();
            strings.forEach(MemoryUtil::memFree);
            dialogOpen = false;
            AlpakaNotifications.send("No File Dialog", "Could not open file picker. Drop .ogg files into alpaka-soundtracks instead.");
        }
    }

    private static void importPickedFile(Path source, String overrideKey, String label, Consumer<String> onAssigned) {
        String error = validateOggFile(source);
        if (error != null) {
            Minecraft.getInstance().execute(() -> AlpakaNotifications.send("Invalid OGG File", error));
            return;
        }
        try {
            Path dir = folder().toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Path srcNorm = source.toAbsolutePath().normalize();
            String savedName;
            if (srcNorm.startsWith(dir) && srcNorm.getParent().equals(dir) && isSafeOggFileName(srcNorm.getFileName().toString())) {
                savedName = srcNorm.getFileName().toString();
            } else {
                String baseName = sanitizeImportName(srcNorm.getFileName().toString());
                Path target = uniqueTarget(dir, baseName);
                Files.copy(srcNorm, target, StandardCopyOption.REPLACE_EXISTING);
                savedName = target.getFileName().toString();
            }
            rescanNow();
            Minecraft.getInstance().execute(() -> {
                AlpakaConfig.instance.islandSoundtrackOverrides.put(overrideKey, savedName);
                AlpakaConfig.save();
                IslandSoundtrackFeature.onConfigChanged();
                AlpakaNotifications.send("Track Assigned", label + " -> " + savedName);
                if (onAssigned != null) onAssigned.accept(savedName);
            });
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not import soundtrack file {}", source, e);
            Minecraft.getInstance().execute(() -> AlpakaNotifications.send("Import Failed", "Could not copy the .ogg file."));
        }
    }

    static String sanitizeImportName(String raw) {
        String cleaned = raw == null ? "track.ogg" : raw.replace('/', '_').replace('\\', '_').replace("..", "_").trim();
        if (!cleaned.toLowerCase(Locale.ROOT).endsWith(".ogg")) cleaned = cleaned + ".ogg";
        if (cleaned.length() <= 4) cleaned = "track.ogg";
        return cleaned;
    }

    static Path uniqueTarget(Path dir, String fileName) {
        Path target = dir.resolve(fileName);
        if (!Files.exists(target)) return target;
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : ".ogg";
        for (int i = 2; ; i++) {
            target = dir.resolve(base + " (" + i + ")" + ext);
            if (!Files.exists(target)) return target;
        }
    }

    /** Creates {@code config/alpaka-soundtracks/} (with a short README if empty) and opens it in the OS file manager. */
    public static void openFolder() {
        Path dir = folder();
        try {
            Files.createDirectories(dir);
            Path readme = dir.resolve("README.txt");
            if (!Files.exists(readme)) {
                Files.writeString(readme, buildFolderReadme());
            }
        } catch (IOException e) {
            LOGGER.warn("Could not create soundtracks folder {}", dir, e);
        }
        rescanNow();
        com.mojang.blaze3d.Blaze3D.openUri(dir.toUri());
    }

    private static String buildFolderReadme() {
        StringBuilder sb = new StringBuilder();
        sb.append("AlpakaAddons — Island Soundtrack\n");
        sb.append("================================\n\n");
        sb.append("Drop mono or stereo OGG Vorbis (.ogg) files here to override any SkyBlock island, zone, or boss fight.\n");
        sb.append("You can also pick any .ogg file from General > Sounds > Island Soundtrack > Manage Tracks.\n\n");
        sb.append("Drop-in island filenames:\n");
        for (SoundtrackCatalog.TrackDef def : SoundtrackCatalog.islands()) {
            sb.append("  ").append(def.slug()).append(".ogg  ->  ").append(def.displayName()).append('\n');
        }
        sb.append("\nDrop-in boss filenames:\n");
        sb.append("  boss_slayer.ogg           ->  All Slayer bosses (or boss_slayer_blaze.ogg, boss_slayer_enderman.ogg, ...)\n");
        sb.append("  boss_dungeon.ogg          ->  All Dungeon bosses (or boss_dungeon_f7.ogg, boss_dungeon_m7.ogg, ...)\n");
        sb.append("  boss_world.ogg            ->  World & Dragon bosses (or boss_dragon.ogg, boss_arachne.ogg, ...)\n");
        sb.append("\nDrop-in zone filenames:\n");
        sb.append("  zone_<zone_slug>.ogg      ->  e.g. zone_dragons_nest.ogg, zone_crystal_nucleus.ogg\n");
        return sb.toString();
    }
}

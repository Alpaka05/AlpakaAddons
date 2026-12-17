package net.alpaka.addons.features.photomode;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.client.AlpakaKeyBinds;
import net.alpaka.addons.client.AlpakaKeyCategory;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.utils.AlpakaPrefix;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Util;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Photo Mode: a key opens a quiet overlay over the world with the HUD and the hand hidden, the
 * picture can be graded and framed like a photo, and the shutter saves it at the window's full
 * resolution into {@code screenshots/alpaka/}.
 *
 * The camera stays the player's own. It turns only as far and as fast as the mouse turns it in
 * the game (right-drag over the picture, at the player's sensitivity), F5 switches the perspective
 * as it always does, and the player does not move while the overlay is open: nothing is seen that
 * the player could not see without it. Nothing is sent to the server either; turning the head
 * sends the same movement updates as looking around does.
 *
 * Saving does not go through the game's screenshot code, which OneClient's Screenshot Message
 * Enhancer replaces: the frame is read back here, after the filters and before the GUI, so the
 * photo holds the filtered world and none of the overlay.
 *
 * While Photo Mode is closed the render hooks return at their first line, so it costs nothing.
 */
public final class PhotoModeFeature {
    private PhotoModeFeature() {}

    public static KeyMapping PHOTO_KEY;

    /** The shortest time between two photos; holding Space would otherwise save one per frame. */
    private static final long MIN_CAPTURE_INTERVAL_MS = 300L;
    /** Photos still being read back or written; more are refused until one is done. */
    private static final int MAX_SAVES_IN_FLIGHT = 3;
    /** How long the saved notice stays in the overlay. */
    static final long NOTICE_MS = 2600L;

    /** Loaded the first time Photo Mode opens, then kept; saved each time it closes. */
    private static PhotoSettings settings;
    /** What the shader is given, worked out again only after a change. */
    private static PhotoGrade grade;
    private static boolean active;
    /** Whether opening Photo Mode hid the HUD, so closing it brings the HUD back. */
    private static boolean hidHud;
    /** Set in renderLevel when the level's depth was kept for this frame's depth of field. */
    private static boolean depthKept;
    private static boolean captureRequested;
    private static long lastCaptureMs;
    private static final AtomicInteger SAVES_IN_FLIGHT = new AtomicInteger();

    /** When the shutter last went off, for the overlay's flash; 0 for never. */
    static long shutterMs;
    /** The overlay's notice after a photo: its text, whether it went well, and when it came. */
    static String noticeText;
    static boolean noticeOk;
    static long noticeMs;

    /** Registers the filter pipeline, at start-up with the mod's other pipelines. */
    public static void init() {
        PhotoModePass.init();
    }

    public static void register() {
        PHOTO_KEY = AlpakaKeyBinds.register(new KeyMapping(
                "key.alpaka.photo_mode",
                InputConstants.Type.KEYBOARD,
                // Unbound until the player picks a key, like every key of the mod.
                InputConstants.UNKNOWN.getValue(),
                AlpakaKeyCategory.CATEGORY
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // Drained every tick, so a press while switched off cannot open it later.
            boolean pressed = false;
            while (PHOTO_KEY.consumeClick()) pressed = true;
            if (!active && PhotoModePass.hasRetired()) PhotoModePass.closeRetired();
            if (pressed && AlpakaConfig.instance.photoModeEnabled && client.player != null && client.level != null
                    && client.gui.screen() == null) {
                client.gui.setScreen(new PhotoModeScreen(settings()));
            }
        });
    }

    public static boolean isActive() {
        return active;
    }

    static PhotoSettings settings() {
        if (settings == null) settings = PhotoSettings.load(settingsFile());
        return settings;
    }

    private static File settingsFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("alpaka-photo-mode").resolve("settings.json").toFile();
    }

    /** {@code screenshots/alpaka} in the game folder. */
    public static File photoFolder() {
        return PhotoFiles.folder(Minecraft.getInstance().gameDirectory);
    }

    /** Opens the photo folder in the system's file manager, made first if there is none yet. */
    public static void openPhotoFolder() {
        File folder = photoFolder();
        try {
            Files.createDirectories(folder.toPath());
        } catch (IOException e) {
            AlpakaAddons.LOGGER.warn("Could not create the photo folder {}", folder, e);
        }
        com.mojang.blaze3d.Blaze3D.openUri(folder.toURI());
    }

    /**
     * For the screenshot tour: Photo Mode open with the values {@code preset} sets on top of the
     * defaults, its panel shown. Not called outside the dev client.
     */
    public static void devOpen(java.util.function.Consumer<PhotoSettings> preset) {
        PhotoSettings s = settings();
        s.reset();
        s.tab = 0;
        preset.accept(s);
        changed();
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof PhotoModeScreen screen) {
            screen.wake();
        } else {
            mc.gui.setScreen(new PhotoModeScreen(s));
        }
    }

    /** Called by the overlay once it is shown. */
    static void begin() {
        active = true;
        grade = null;
        depthKept = false;
        captureRequested = false;
        Hud hud = Minecraft.getInstance().gui.hud;
        // Hidden the way F1 hides it, which also takes the hand, the block outline and every other
        // mod's HUD with it.
        hidHud = !hud.isHidden();
        if (hidHud) hud.toggle();
    }

    /** Called by the overlay when it goes, whatever replaced it. */
    static void end() {
        active = false;
        depthKept = false;
        captureRequested = false;
        Hud hud = Minecraft.getInstance().gui.hud;
        if (hidHud && hud.isHidden()) hud.toggle();
        hidHud = false;
        PhotoModePass.release();
        if (settings != null) settings.save(settingsFile());
    }

    /** Tells the pass that a setting changed. */
    static void changed() {
        grade = null;
    }

    private static PhotoGrade grade() {
        if (grade == null) grade = PhotoGrade.of(settings());
        return grade;
    }

    /**
     * Asks for the next frame to be saved, from the overlay's button, Space or F2. Refused (false)
     * while Photo Mode is closed, the last photo is too recent or too many are still being saved.
     */
    public static boolean takePhoto() {
        if (!active || captureRequested) return false;
        long now = Util.getMillis();
        if (now - lastCaptureMs < MIN_CAPTURE_INTERVAL_MS || SAVES_IN_FLIGHT.get() >= MAX_SAVES_IN_FLIGHT) return false;
        captureRequested = true;
        lastCaptureMs = now;
        shutterMs = now;
        if (AlpakaConfig.instance.photoModeShutterSound) {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1.25f, 0.6f));
        }
        return true;
    }

    // ---- Render hooks (GameRendererPhotoModeMixin) -------------------------------------------

    /**
     * renderLevel asks whether the post effects list is empty to decide if the level's depth may be
     * cleared before the hand is drawn. While the depth of field needs that depth, the answer is
     * "not empty": the hand then gets a depth buffer of its own, as with any post effect, and the
     * level's depth is still there when the filter pass runs.
     */
    public static boolean postEffectsEmpty(boolean empty) {
        if (!active) return empty;
        boolean wantDepth = !PhotoModePass.isBroken() && grade().aperture > 0.0f;
        depthKept = !empty || wantDepth;
        return empty && !wantDepth;
    }

    /** Right after vanilla's post effects, before the GUI: the filters, then the photo if one is due. */
    public static void afterPostEffects(RenderTarget main) {
        if (!active) return;
        boolean depth = depthKept;
        depthKept = false;
        PhotoSettings s = settings();
        PhotoGrade g = grade();
        boolean filtered = g.changesPicture(s.aspect) && PhotoModePass.run(main, g, s.aspect, depth);
        if (captureRequested) {
            captureRequested = false;
            SAVES_IN_FLIGHT.incrementAndGet();
            PhotoModePass.capture(main, s.aspect, filtered, PhotoModeFeature::save);
        }
    }

    // ---- Saving -------------------------------------------------------------------------------

    /** Gets the read-back picture on the render thread and writes it on the IO pool. */
    private static void save(NativeImage image) {
        if (image == null) {
            SAVES_IN_FLIGHT.decrementAndGet();
            failed("Could not read the picture back");
            return;
        }
        File folder = photoFolder();
        String stamp = Util.getFilenameFormattedDateTime();
        Util.ioPool().execute(() -> {
            try (image) {
                Files.createDirectories(folder.toPath());
                File file;
                // Two photos in the same second must not pick the same free name.
                synchronized (PhotoModeFeature.class) {
                    file = PhotoFiles.next(folder, stamp);
                    image.writeToFile(file);
                }
                Minecraft.getInstance().execute(() -> saved(file));
            } catch (IOException | RuntimeException e) {
                AlpakaAddons.LOGGER.warn("Could not save a photo", e);
                String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                Minecraft.getInstance().execute(() -> failed(reason));
            } finally {
                SAVES_IN_FLIGHT.decrementAndGet();
            }
        });
    }

    private static void saved(File file) {
        notice("Saved as " + file.getName(), true);
        Component name = Component.literal(file.getName()).withStyle(style -> style
                .withUnderlined(true)
                .withClickEvent(new ClickEvent.OpenFile(file.getAbsoluteFile())));
        Component folder = Component.literal("[Open Folder]").withStyle(style -> style
                .withColor(ChatFormatting.GRAY)
                .withClickEvent(new ClickEvent.OpenFile(file.getAbsoluteFile().getParentFile())));
        AlpakaPrefix.send(Component.literal("Photo saved: ").append(name).append(" ").append(folder));
    }

    private static void failed(String reason) {
        notice("Photo not saved", false);
        AlpakaPrefix.send(Component.literal("Could not save the photo: " + reason).withStyle(ChatFormatting.RED));
    }

    private static void notice(String text, boolean ok) {
        noticeText = text;
        noticeOk = ok;
        noticeMs = Util.getMillis();
    }
}

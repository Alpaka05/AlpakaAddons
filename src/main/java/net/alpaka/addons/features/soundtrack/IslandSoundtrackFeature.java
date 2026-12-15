package net.alpaka.addons.features.soundtrack;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.alpaka.addons.features.slayer.SlayerQuestDetector;
import net.alpaka.addons.features.slayer.SlayerType;
import net.alpaka.addons.features.waypoints.Islands;
import net.alpaka.addons.mixin.BossHealthOverlayAccessor;
import net.alpaka.addons.utils.DungeonState;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Island Soundtrack feature: plays per-island, per-zone, and boss-fight music on Hypixel SkyBlock
 * with smooth equal-power crossfading, built-in original compositions, and local OGG overrides.
 */
public final class IslandSoundtrackFeature {

    private static final SoundtrackResolver RESOLVER = new SoundtrackResolver();
    private static final SoundtrackPlayer PLAYER = new SoundtrackPlayer();

    /** Active preview key (from Manage Tracks screen or /alpakasoundtrack play), or null. */
    private static volatile String previewKey = null;
    /** If the active preview started on a local file, remember that path so deleting it stops preview instead of silently switching. */
    private static volatile java.nio.file.Path previewedLocalPath = null;
    /** True when the active preview was started from IslandSoundtrackScreen (cleared on screen close). */
    private static volatile boolean previewFromScreen = false;
    /** Set when Hypixel prints the dungeon run completion banner so boss music ends after victory. */
    private static volatile boolean dungeonBossDefeated = false;
    /** Last zone parsed from the SkyBlock sidebar, exposed for the "Current" UI button. */
    private static volatile String lastObservedZone = "";
    private static int tickCounter = 0;
    private static String lastNotifiedTrackKey = null;

    private IslandSoundtrackFeature() {}

    public static void register() {
        SoundtrackCatalog.registerSoundEvents();
        ClientTickEvents.END_CLIENT_TICK.register(IslandSoundtrackFeature::onTick);
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> { if (!overlay) onChat(msg); });
        ClientReceiveMessageEvents.GAME_CANCELED.register((msg, overlay) -> { if (!overlay) onChat(msg); });
    }

    private static void onChat(Component message) {
        if (!DungeonState.getInBossRoom() || dungeonBossDefeated) return;
        String clean = SkyblockUtils.cleanColor(message.getString()).trim();
        if (clean.contains(": ")) return;
        if (clean.contains("> EXTRA STATS <") || (clean.contains("Defeated ") && clean.contains(" in "))) {
            dungeonBossDefeated = true;
            RESOLVER.clearBossHold();
        }
    }

    private static void onTick(Minecraft mc) {
        AlpakaConfig cfg = AlpakaConfig.instance;
        boolean previewing = previewKey != null && !previewKey.isBlank();
        if (!cfg.islandSoundtrackEnabled && !previewing) {
            if (PLAYER.isPlayingAny()) {
                PLAYER.update(null, cfg.islandSoundtrackVolume, Math.min(1.0f, cfg.islandSoundtrackCrossfadeSeconds));
            }
            lastNotifiedTrackKey = null;
            return;
        }

        // Keep Islands fresh even if Waypoints is switched off.
        boolean onSkyblock = SkyblockUtils.isOnSkyblock();
        Islands.refresh(mc, onSkyblock && (tickCounter++ % 10) == 0);

        boolean dead = mc.player != null && mc.player.isDeadOrDying();
        if (dead) {
            RESOLVER.clearBossHold();
        }

        String zone = onSkyblock ? SoundtrackResolver.parseSidebarZone(SkyblockUtils.getSidebarLines()) : "";
        lastObservedZone = zone;

        String dungeonBossFloor = (onSkyblock && !dead && DungeonState.getInBossRoom() && !dungeonBossDefeated)
                ? DungeonState.getFloor() : null;
        String slayerBossType = null;
        if (onSkyblock && !dead) {
            SlayerQuestDetector.INSTANCE.refresh();
            if (SlayerQuestDetector.INSTANCE.getInBossFight()) {
                SlayerType active = SlayerQuestDetector.INSTANCE.getActiveType();
                slayerBossType = active == null ? "generic" : active.name().toLowerCase(Locale.ROOT);
            }
        }
        String worldBoss = (onSkyblock && !dead) ? detectWorldBoss(mc) : null;

        // If a previewed local file disappeared on disk, clear the stale preview before resolving so
        // it does not silently switch to a built-in fallback or leave vanilla music suppressed.
        if (previewing) {
            SoundtrackResolver.ResolvedTrack livePreview = RESOLVER.previewTrackFor(
                    previewKey, cfg.islandSoundtrackOverrides, cfg.islandSoundtrackUseBuiltin);
            if (!isPreviewStillValid(livePreview, previewedLocalPath)) {
                stopPreview();
                previewing = false;
            }
        }

        SoundtrackResolver.Context ctx = new SoundtrackResolver.Context(
                cfg.islandSoundtrackEnabled,
                cfg.islandSoundtrackUseBuiltin,
                cfg.islandSoundtrackBossMusic,
                onSkyblock,
                Islands.world(),
                Islands.current(),
                Islands.isKnown(),
                zone,
                dungeonBossFloor,
                slayerBossType,
                worldBoss,
                previewKey,
                cfg.islandSoundtrackOverrides,
                System.currentTimeMillis()
        );

        SoundtrackResolver.ResolvedTrack desired = RESOLVER.resolve(ctx);
        boolean startedNew = PLAYER.update(desired, cfg.islandSoundtrackVolume, cfg.islandSoundtrackCrossfadeSeconds);

        if (startedNew && desired != null && cfg.islandSoundtrackNowPlaying && !previewing) {
            if (!desired.key().equals(lastNotifiedTrackKey)) {
                lastNotifiedTrackKey = desired.key();
                AlpakaNotifications.send("Now Playing", desired.displayTitle());
            }
        } else if (desired == null) {
            lastNotifiedTrackKey = null;
        }
    }

    private static String detectWorldBoss(Minecraft mc) {
        if (mc == null || mc.gui == null || mc.gui.hud == null) return null;
        var bossOverlay = mc.gui.hud.getBossOverlay();
        if (!(bossOverlay instanceof BossHealthOverlayAccessor accessor)) return null;
        Map<UUID, LerpingBossEvent> events = accessor.alpaka$getEvents();
        if (events == null || events.isEmpty()) return null;
        List<String> names = new ArrayList<>(events.size());
        for (LerpingBossEvent event : events.values()) {
            if (event != null && event.getName() != null) {
                names.add(SkyblockUtils.cleanColor(event.getName().getString()));
            }
        }
        return SoundtrackResolver.matchWorldBoss(names);
    }

    /**
     * Used by {@code MusicManagerMixin} to keep vanilla background music out of the way while a
     * soundtrack deck is active/fading or an island/zone is explicitly muted. When Built-in
     * Soundtrack is off and an island has no local file, yields cleanly to vanilla music.
     */
    public static boolean shouldSuppressVanillaMusic() {
        if (PLAYER.isPlayingAny()) return true;
        if (previewKey != null && !previewKey.isBlank()) return true;
        if (!AlpakaConfig.instance.islandSoundtrackEnabled) return false;
        return RESOLVER.wasExplicitlyMuted();
    }

    /** Called when settings or overrides change so the new track crossfades in promptly. */
    public static void onConfigChanged() {
        RESOLVER.clearBossHold();
        if (!AlpakaConfig.instance.islandSoundtrackEnabled && previewKey == null) {
            lastNotifiedTrackKey = null;
        }
    }

    /** Resets per-world boss flags on world change; called from {@code SessionLifecycle}. */
    public static void onWorldChange() {
        dungeonBossDefeated = false;
        RESOLVER.clearBossHold();
    }

    /**
     * Starts previewing {@code key} if it resolves to an actual built-in or local track.
     * Returns the resolved track (or {@code null} without mutating preview state if unresolvable).
     */
    public static SoundtrackResolver.ResolvedTrack startPreview(String key, boolean fromScreen) {
        SoundtrackResolver.ResolvedTrack resolved = RESOLVER.previewTrackFor(
                key, AlpakaConfig.instance.islandSoundtrackOverrides, AlpakaConfig.instance.islandSoundtrackUseBuiltin);
        if (resolved == null) return null;
        previewKey = key;
        previewedLocalPath = resolved.kind() == SoundtrackResolver.SourceKind.LOCAL_FILE ? resolved.localPath() : null;
        previewFromScreen = fromScreen;
        return resolved;
    }

    static boolean isPreviewStillValid(SoundtrackResolver.ResolvedTrack livePreview, java.nio.file.Path expectedLocalPath) {
        if (livePreview == null) return false;
        if (expectedLocalPath == null) return true;
        return livePreview.kind() == SoundtrackResolver.SourceKind.LOCAL_FILE
                && expectedLocalPath.equals(livePreview.localPath());
    }

    public static void stopPreview() {
        previewKey = null;
        previewedLocalPath = null;
        previewFromScreen = false;
    }

    /** Called when {@code IslandSoundtrackScreen} closes so Manager previews never stick indefinitely. */
    public static void onManagerScreenClosed() {
        if (previewFromScreen) {
            stopPreview();
        }
    }

    public static boolean canPreviewKey(String key) {
        return RESOLVER.previewTrackFor(
                key, AlpakaConfig.instance.islandSoundtrackOverrides, AlpakaConfig.instance.islandSoundtrackUseBuiltin) != null;
    }

    public static boolean isPreviewing() {
        return previewKey != null && !previewKey.isBlank();
    }

    public static boolean isPreviewingKey(String key) {
        return key != null && key.equals(previewKey);
    }

    public static String activeTrackKey() {
        SoundtrackResolver.ResolvedTrack track = PLAYER.currentTrack();
        return track == null ? null : track.key();
    }

    public static String nowPlayingLabel() {
        SoundtrackResolver.ResolvedTrack track = PLAYER.currentTrack();
        return track == null ? "Nothing playing" : track.displayTitle();
    }

    /** Live sidebar zone, reading directly from the scoreboard even if Island Soundtrack is currently off. */
    public static String currentZone() {
        if (SkyblockUtils.isOnSkyblock()) {
            String live = SoundtrackResolver.parseSidebarZone(SkyblockUtils.getSidebarLines());
            if (!live.isEmpty()) return live;
        }
        return lastObservedZone;
    }

    /** Human-readable status lines for {@code /alpakasoundtrack}. */
    public static List<String> statusLines() {
        AlpakaConfig cfg = AlpakaConfig.instance;
        String zone = currentZone();
        List<String> lines = new ArrayList<>();
        lines.add("§6--- Island Soundtrack ---");
        lines.add("§7Enabled: " + (cfg.islandSoundtrackEnabled ? "§aon" : "§coff")
                + " §7| Volume: §f" + Math.round(cfg.islandSoundtrackVolume * 100) + "%"
                + " §7| Crossfade: §f" + String.format(Locale.ROOT, "%.1fs", cfg.islandSoundtrackCrossfadeSeconds));
        lines.add("§7Island: §f" + Islands.current() + (Islands.isKnown() ? "" : " §8(settling)")
                + " §7| Zone: §f" + (zone.isEmpty() ? "—" : zone));
        lines.add("§7Now Playing: §e" + nowPlayingLabel()
                + (isPreviewing() ? " §8(preview)" : ""));
        lines.add("§7Local OGGs: §f" + SoundtrackLibrary.availableFiles().size()
                + " §8(" + SoundtrackLibrary.folder() + ")");
        lines.add("§8Use /alpakasoundtrack play <slug>, stop, or reload.");
        return lines;
    }

    public static void stopAll() {
        previewKey = null;
        previewedLocalPath = null;
        previewFromScreen = false;
        dungeonBossDefeated = false;
        PLAYER.stopAllImmediately();
        RESOLVER.reset();
        lastNotifiedTrackKey = null;
    }
}

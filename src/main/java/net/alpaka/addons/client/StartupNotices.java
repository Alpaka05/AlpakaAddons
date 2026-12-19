package net.alpaka.addons.client;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.slayer.SlayerDropTracker;
import net.alpaka.addons.utils.ModVersion;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

import java.net.URI;

/**
 * Messages that have to wait until the player is in game: a settings file that had to be restored,
 * and, once after an update, what changed.
 *
 * Both are local chat lines. The update note waits for Skyblock, since what it is about is there.
 */
public final class StartupNotices {
    private static final String RELEASES_URL = "https://github.com/Alpaka05/AlpakaAddons/releases/latest";

    private static boolean loadNoticeShown = false;
    private static boolean updateNoticeDone = false;

    private StartupNotices() {}

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
    }

    /**
     * Says in chat, once a player is in a world, that one of the mod's files couldn't be read and
     * what that means. Any thread; files are often read in the background.
     */
    public static void fileProblem(String message) {
        FILE_PROBLEMS.add(message);
    }

    private static final java.util.Queue<String> FILE_PROBLEMS = new java.util.concurrent.ConcurrentLinkedQueue<>();

    private static void tick() {
        if (loadNoticeShown && updateNoticeDone && FILE_PROBLEMS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        for (String problem; (problem = FILE_PROBLEMS.poll()) != null; ) SlayerDropTracker.sendModMessage("§e" + problem);

        if (!loadNoticeShown) {
            loadNoticeShown = true;
            String notice = AlpakaConfig.takeLoadNotice();
            if (notice != null) SlayerDropTracker.sendModMessage(notice);
        }

        if (!updateNoticeDone && SkyblockUtils.isOnSkyblock()) {
            updateNoticeDone = true;
            showUpdateNotice();
        }
    }

    /**
     * Once per update: which version is running now and where the release notes are. A fresh
     * install says nothing; its config did not exist before this start.
     */
    private static void showUpdateNotice() {
        AlpakaConfig cfg = AlpakaConfig.instance;
        String current = ModVersion.mod();
        String previous = cfg.lastSeenVersion == null ? "" : cfg.lastSeenVersion;
        if (current.equals(previous)) return;

        // Settings that fell back to the defaults have no last version, which would read as an
        // update from before 1.2.20; the player hears about the settings file instead.
        boolean updated = AlpakaConfig.existedAtStart() && !AlpakaConfig.defaultsStandIn();
        cfg.lastSeenVersion = current;
        AlpakaConfig.save();
        if (!updated) return;

        SlayerDropTracker.sendModMessage(Component.literal("§7Updated to §f" + current + "§7. ")
                .append(Component.literal("[Release Notes]").withStyle(style -> style
                        .withColor(ChatFormatting.AQUA)
                        .withClickEvent(new ClickEvent.OpenUrl(URI.create(RELEASES_URL)))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal(RELEASES_URL))))));

        // Every config from before 1.2.20 lacks the field, so an empty one means an update from a
        // version that could still post to party and guild chat by itself.
        if (previous.isEmpty()) {
            SlayerDropTracker.sendModMessage("§7The mod no longer sends chat by itself: the automatic §f!since§7 party reply "
                    + "and the guild drop announcement are gone. §fShare Buttons on RNG Drops§7 "
                    + "in §f/aa§7 adds buttons that fill your chat box instead.");
        }
    }
}

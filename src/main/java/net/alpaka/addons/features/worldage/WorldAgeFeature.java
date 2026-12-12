package net.alpaka.addons.features.worldage;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.slayer.SlayerDropTracker;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.alpaka.addons.utils.SkyblockUtils;

/**
 * The server's world age: the day the Performance HUD shows, and the chat notice on joining a
 * SkyBlock server with its age and when it was last visited.
 */
public class WorldAgeFeature {

    private static String currentServerKey = "";
    private static long currentServerJoinTime = 0L;
    private static final Map<String, Long> SERVER_LEAVE_MAP = new HashMap<>();
    /**
     * Client ticks to wait after joining before reading the clock and the sidebar, so the overworld
     * clock and the scoreboard packets have arrived. 50 ticks is the 2.5 seconds this used to sleep.
     */
    private static final int JOIN_DELAY_TICKS = 50;
    private static int joinCountdownTicks = 0;
    private static final Pattern HYPIXEL_DATE_SERVER_PATTERN = Pattern.compile("\\d{1,2}/\\d{1,2}/\\d{2,4}\\s+([a-zA-Z0-9_-]+)");

    /** How often the presence timestamp is refreshed while the player stays on one server. */
    private static final long PRESENCE_STAMP_INTERVAL_MS = 1000L;
    private static long lastPresenceStampMs = 0L;

    public static void registerEvents() {
        ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity == Minecraft.getInstance().player) {
                leaveCurrentServer();
                onServerJoin();
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> leaveCurrentServer());

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            stampPresence();
            if (joinCountdownTicks <= 0) return;
            if (--joinCountdownTicks == 0) {
                processServerJoin();
            }
        });
    }

    /**
     * Stamps the server being left one last time and forgets it, so its "last visited" time is when
     * the player actually left, not whenever they come back to it. The next server only becomes the
     * current one once it has been recognized as a SkyBlock server.
     */
    private static void leaveCurrentServer() {
        if (currentServerKey.isEmpty()) return;
        SERVER_LEAVE_MAP.put(currentServerKey, System.currentTimeMillis());
        currentServerKey = "";
    }

    /**
     * Arms the delayed join read.
     *
     * Counted in client ticks rather than slept off on a thread of its own: the work has to happen
     * on the client thread anyway, so a thread that exists only to sleep and then hand back is pure
     * overhead - and ticks are the better clock here, since they stop while the game is loading
     * instead of running the countdown out before a single packet has arrived.
     */
    private static void onServerJoin() {
        long now = System.currentTimeMillis();
        if (now - currentServerJoinTime < 2000L) {
            return;
        }
        currentServerJoinTime = now;
        joinCountdownTicks = JOIN_DELAY_TICKS;
    }

    private static String getServerKey() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return "";

        String sidebarId = getSidebarServerId();
        if (!sidebarId.isEmpty()) {
            return "hypixel_" + sidebarId;
        }

        var serverData = mc.getCurrentServer();
        String ip = serverData != null && serverData.ip != null ? serverData.ip : "local";
        int levelId = System.identityHashCode(mc.level);

        return ip + "_lvl_" + levelId;
    }

    private static String getSidebarServerId() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return "";
        try {
            Scoreboard scoreboard = mc.level.getScoreboard();
            Objective objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
            if (objective != null) {
                for (PlayerScoreEntry entry : scoreboard.listPlayerScores(objective)) {
                    String lineText = "";
                    PlayerTeam team = scoreboard.getPlayersTeam(entry.owner());
                    if (team != null) {
                        String prefix = team.getPlayerPrefix() != null ? team.getPlayerPrefix().getString() : "";
                        String ownerName = entry.ownerName() != null ? entry.ownerName().getString() : "";
                        String suffix = team.getPlayerSuffix() != null ? team.getPlayerSuffix().getString() : "";
                        lineText = prefix + ownerName + suffix;
                    } else if (entry.ownerName() != null) {
                        lineText = entry.ownerName().getString();
                    } else {
                        lineText = entry.owner();
                    }

                    String clean = SkyblockUtils.cleanColor(lineText);
                    Matcher m = HYPIXEL_DATE_SERVER_PATTERN.matcher(clean);
                    if (m.find()) {
                        return m.group(1);
                    }
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    private static void processServerJoin() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        if (!AlpakaConfig.instance.worldAgeJoinMessageEnabled) return;
        if (!SkyblockUtils.isOnSkyblock()) return;

        String newServerKey = getServerKey();
        if (newServerKey.isEmpty()) return;

        long now = System.currentTimeMillis();
        boolean recentlyVisited = false;
        long timeAgoSec = 0L;
        long thresholdMs = (long) AlpakaConfig.instance.worldAgeRecentThresholdSec * 1000L;
        // Servers left longer ago than that never count as recently visited, so the map need not
        // keep them; without this it grows by one entry per server for the whole session.
        SERVER_LEAVE_MAP.values().removeIf(leftMs -> now - leftMs > thresholdMs);

        if (SERVER_LEAVE_MAP.containsKey(newServerKey)) {
            long lastLeftMs = SERVER_LEAVE_MAP.get(newServerKey);
            // Time away is up to the join, not to now: the server left was stamped when the player
            // entity changed, and this runs the join delay later. A respawn on the same server
            // comes out near zero, as before.
            long diffMs = currentServerJoinTime - lastLeftMs;
            if (diffMs <= thresholdMs && diffMs >= 2000L) {
                recentlyVisited = true;
                timeAgoSec = diffMs / 1000L;
            }
        }

        currentServerKey = newServerKey;
        SERVER_LEAVE_MAP.put(newServerKey, now);

        if (!AlpakaConfig.instance.worldAgeJoinMessageEnabled) return;

        long day = getWorldDay();
        String dayText = day == WorldClockTracker.UNKNOWN_DAY
                ? "§7day unknown"
                : (day > 30 ? "§c" : (day >= 25 ? "§6" : "§a")) + "Day " + day;

        if (recentlyVisited) {
            String timeAgoStr = formatTimeAgo(timeAgoSec);
            SlayerDropTracker.sendModMessage("§7Joined server: " + dayText + " §7(visited §e" + timeAgoStr + "§7 ago).");
        } else {
            SlayerDropTracker.sendModMessage("§7Joined server: " + dayText + "§7.");
        }
    }

    private static String formatTimeAgo(long seconds) {
        if (seconds >= 60) {
            long m = seconds / 60;
            long s = seconds % 60;
            return s > 0 ? m + " min " + s + " s" : m + " min";
        }
        return seconds + " s";
    }

    public static int getDayColor(long day) {
        if (day == WorldClockTracker.UNKNOWN_DAY) {
            return 0xFFAAAAAA; // Gray (unknown)
        } else if (day > 30) {
            return 0xFFFF5555; // Red (>30)
        } else if (day >= 25) {
            return 0xFFFFAA00; // Orange (25-30)
        } else {
            return 0xFF55FF55; // Green (<25)
        }
    }

    /** The server's day, or {@link WorldClockTracker#UNKNOWN_DAY}; see {@link WorldClockTracker}. */
    public static long getWorldDay() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return WorldClockTracker.UNKNOWN_DAY;
        return WorldClockTracker.getDay(mc.level);
    }

    /**
     * Keeps SERVER_LEAVE_MAP holding when the player was LAST active on the current server.
     * Throttled to once a second: the value it stores is only ever read at second resolution.
     */
    private static void stampPresence() {
        long nowMs = System.currentTimeMillis();
        if (!currentServerKey.isEmpty() && nowMs - lastPresenceStampMs >= PRESENCE_STAMP_INTERVAL_MS) {
            lastPresenceStampMs = nowMs;
            SERVER_LEAVE_MAP.put(currentServerKey, nowMs);
        }
    }
}

package net.alpaka.addons.features.dungeonrun;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.client.AlpakaKeyBinds;
import net.alpaka.addons.client.AlpakaKeyCategory;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.dungeon.room.PuzzleTab;
import net.alpaka.addons.features.dungeonmap.DungeonParty;
import net.alpaka.addons.features.dungeonmap.PartyMember;
import net.alpaka.addons.utils.AlpakaPrefix;
import net.alpaka.addons.utils.DungeonState;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dungeon Run Timeline: records every Catacombs run from the chat, the tab list and the sidebar, and
 * shows it afterwards as a timeline with splits against the best run on the floor
 * ({@link RunTimelineScreen}).
 *
 * It only reads what the game already shows the player, and sends nothing: the line at the end of
 * a run is written into the player's own chat, and clicking it opens the window here.
 */
public final class DungeonRunTimeline {

    public static KeyMapping KEY;

    /** The click event path of the end-of-run line; the floor and the run's id follow. */
    private static final String CLICK_PATH = "dungeon_run/";
    private static final Pattern ELAPSED = Pattern.compile("Time Elapsed: (?:(\\d{1,2})h )?(?:(\\d{1,2})m )?(\\d{1,2})s");
    /** How long a run left by a disconnect waits to be picked up again on rejoining. */
    private static final long RESUME_WINDOW_MS = 10 * 60_000L;
    /** How far the run's start read from the sidebar may be off a left run's for it to be the same run. */
    private static final long RESUME_MATCH_MS = 15_000L;
    /** A run shorter than this that the boss never ended is no run (joined and left at once). */
    private static final long MIN_RUN_MS = 10_000L;
    /** How long a window asked for by key or command waits for the screen to be free. */
    private static final long OPEN_WAIT_MS = 2_000L;

    private static RunRecorder current;
    /** A run the player was taken out of (disconnect, server restart), kept for their return. */
    private static RunRecorder suspended;
    private static long suspendedAt;
    private static long countdownEndAt = -1;
    private static int ticks;

    private static boolean openRequested;
    private static String openFloor;
    private static long openRequestedAt;

    private DungeonRunTimeline() {}

    public static void register() {
        KEY = AlpakaKeyBinds.register(new KeyMapping("key.alpaka.dungeon_run_timeline", InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(), AlpakaKeyCategory.CATEGORY));
        ClientTickEvents.END_CLIENT_TICK.register(DungeonRunTimeline::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) onChat(message);
        });
        // A line another mod hides (SkyHanni's dungeon chat filter) still happened.
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
            if (!overlay) onChat(message);
        });
        // "/alpakaruns" or "/alpakaruns f7", named like /alpakahud. It only opens the window, so it
        // works with the recording switched off too, for the runs already saved.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommands.literal("alpakaruns")
                        .executes(context -> {
                            requestOpen(null);
                            return 1;
                        })
                        .then(ClientCommands.argument("floor", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(RunStore.floors(), builder))
                                .executes(context -> {
                                    requestOpen(floorArgument(StringArgumentType.getString(context, "floor")));
                                    return 1;
                                }))));
    }

    private static boolean enabled() {
        return AlpakaConfig.instance.dungeonRunTimelineEnabled;
    }

    // ----------------------------------------------------------------------------------- opening

    /** Opens the window on {@code floor}'s latest run, or on the latest run of all for null. */
    public static void open(Screen parent, String floor, String runId) {
        Minecraft.getInstance().gui.setScreen(new RunTimelineScreen(parent, floor, runId));
    }

    /**
     * Asks for the window from a key or a command. The chat a command was typed in is still closing,
     * so the window opens on the next tick the screen is free.
     */
    private static void requestOpen(String floor) {
        openRequested = true;
        openFloor = floor;
        openRequestedAt = System.currentTimeMillis();
    }

    /** "f7", "M7", "e", "entrance" to the floor's file name; anything else opens the latest run. */
    static String floorArgument(String text) {
        if (text == null) return null;
        String floor = text.trim().toUpperCase(Locale.ROOT);
        if (floor.equals("ENTRANCE")) floor = "E";
        return RunStore.validFloor(floor) ? floor : null;
    }

    /**
     * The end-of-run line's click: opens that run. True when the event was one of these, whatever
     * came of it; called for every click on a chat line (ChatScreenMixin).
     */
    public static boolean handleClick(ClickEvent.Custom event) {
        Identifier id = event.id();
        if (!AlpakaAddons.MOD_ID.equals(id.getNamespace()) || !id.getPath().startsWith(CLICK_PATH)) return false;
        String[] parts = id.getPath().substring(CLICK_PATH.length()).split("/", 2);
        String floor = floorArgument(parts[0]);
        open(Minecraft.getInstance().gui.screen(), floor, parts.length > 1 ? parts[1] : null);
        return true;
    }

    // --------------------------------------------------------------------------------- recording

    private static void onChat(Component message) {
        if (!enabled()) return;
        long now = System.currentTimeMillis();
        String line = message.getString();
        if (RunChat.COUNTDOWN_LINE.equals(RunChat.clean(line))) countdownEndAt = now + 1_000L;
        if (current == null) return;
        DungeonRun done = current.onChat(line, now);
        if (done != null) finished(done);
    }

    private static void tick(Minecraft mc) {
        boolean pressed = false;
        while (KEY != null && KEY.consumeClick()) pressed = true;
        long now = System.currentTimeMillis();
        if (pressed && enabled() && mc.gui.screen() == null) requestOpen(null);
        if (openRequested) {
            if (now - openRequestedAt > OPEN_WAIT_MS) openRequested = false;
            else if (mc.gui.screen() == null && mc.player != null) {
                openRequested = false;
                open(null, openFloor, null);
            }
        }
        if (!enabled()) {
            current = null;
            suspended = null;
            return;
        }

        if (current != null) {
            DungeonRun done = current.tick(now);
            if (done != null) finished(done);
        }
        if (++ticks % 10 != 0 || mc.player == null) return;
        String floor = DungeonState.getFloor();
        if (floor == null) return;
        if (current == null || !current.floor().equals(floor)) {
            current = new RunRecorder(floor, mc.player.getName().getString(), now, countdownEndAt);
        }
        if (current.finished()) return;

        if (ticks % 40 == 0) {
            List<RunRecorder.Member> members = new ArrayList<>();
            for (PartyMember member : DungeonParty.INSTANCE.read(mc)) {
                members.add(new RunRecorder.Member(member.getName(), member.getDungeonClass()));
            }
            current.onParty(members);
        }
        PuzzleTab.Parsed puzzles = PuzzleTab.current();
        Map<String, RunRecorder.PuzzleSeen> seen = new HashMap<>();
        for (PuzzleTab.Entry entry : puzzles.entries().values()) {
            char status = switch (entry.status()) {
                case SOLVED -> 'S';
                case FAILED -> 'F';
                case OPEN -> 'O';
            };
            seen.put(entry.puzzle().tabName(), new RunRecorder.PuzzleSeen(status, entry.player()));
        }
        current.onPuzzles(seen, puzzles.present(), now);

        if (!current.anchored() && ticks % 20 == 0) readElapsed(floor, now);
    }

    /**
     * The sidebar's elapsed time, for a run joined late. A run the player was taken out of a little
     * earlier on the same floor, whose start matches, is picked up again instead of starting anew.
     */
    private static void readElapsed(String floor, long now) {
        int seconds = -1;
        for (String line : SkyblockUtils.getSidebarLines()) {
            if (!line.contains("Time Elapsed")) continue;
            Matcher m = ELAPSED.matcher(line);
            if (m.find()) {
                seconds = number(m.group(1)) * 3600 + number(m.group(2)) * 60 + number(m.group(3));
                break;
            }
        }
        if (seconds <= 0) return;
        if (suspended != null) {
            long start = now - seconds * 1_000L;
            boolean same = suspended.floor().equals(floor) && suspended.anchored()
                    && now - suspendedAt < RESUME_WINDOW_MS && Math.abs(start - suspended.anchor()) < RESUME_MATCH_MS;
            if (same) current = suspended;
            suspended = null;
            if (same) return;
        }
        current.onElapsed(seconds, now);
    }

    private static int number(String digits) {
        return digits == null ? 0 : Integer.parseInt(digits);
    }

    /** World change or disconnect: a run in progress is kept aside for a rejoin. */
    public static void reset() {
        RunRecorder left = current;
        current = null;
        if (left == null || left.finished()) return;
        if (left.ending()) {
            // The end screen was printed and the player left before its last line arrived.
            finished(left.close());
        } else if (left.anchored()) {
            suspended = left;
            suspendedAt = System.currentTimeMillis();
        }
    }

    private static void finished(DungeonRun run) {
        if (run == null) return;
        if (!run.completed && run.durationMs < MIN_RUN_MS) return;
        RunStore.Added added = RunStore.add(run, AlpakaConfig.instance.dungeonRunTimelineKeep);
        if (AlpakaConfig.instance.dungeonRunTimelineChatHint) sendHint(run, added);
    }

    // ------------------------------------------------------------------------------- the chat line

    /**
     * "[Alpaka] F7 5:54 (S+) · +12.0s vs best · Open Timeline", clickable as a whole and short enough
     * for one line of the default chat width. Only written into the player's own chat.
     */
    private static void sendHint(DungeonRun run, RunStore.Added added) {
        ClickEvent click = new ClickEvent.Custom(
                Identifier.fromNamespaceAndPath(AlpakaAddons.MOD_ID, CLICK_PATH + run.floor.toLowerCase(Locale.ROOT) + "/" + run.id),
                Optional.empty());
        MutableComponent line = Component.empty().withStyle(style -> style
                .withClickEvent(click)
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Opens the timeline of this run"))));
        line.append(Component.literal(DungeonRun.floorShort(run.floor) + " ").withStyle(ChatFormatting.GRAY));
        line.append(Component.literal(RunFormat.clock(run.completed ? run.timeMs() : run.durationMs)).withStyle(ChatFormatting.WHITE));
        if (run.completed && run.rank != null) line.append(Component.literal(" (" + run.rank + ")").withStyle(ChatFormatting.GRAY));
        String verdict = null;
        ChatFormatting color = ChatFormatting.GRAY;
        if (added.newBest() && added.previousBest() != null) {
            verdict = "New best, " + RunFormat.deltaSeconds(run.timeMs() - added.previousBest().timeMs());
            color = ChatFormatting.GOLD;
        } else if (added.newBest()) {
            verdict = "First best on " + DungeonRun.floorShort(run.floor);
            color = ChatFormatting.GOLD;
        } else if (run.eligibleForBest() && added.previousBest() != null) {
            long delta = run.timeMs() - added.previousBest().timeMs();
            verdict = RunFormat.deltaSeconds(delta) + " vs best";
            color = delta <= 0 ? ChatFormatting.GREEN : ChatFormatting.RED;
        } else if (!run.completed) {
            verdict = "Boss not defeated";
            color = ChatFormatting.RED;
        } else if (run.partial) {
            verdict = "Joined late";
        }
        if (verdict != null) {
            line.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY));
            line.append(Component.literal(verdict).withStyle(color));
        }
        line.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY));
        line.append(Component.literal("Open Timeline").withStyle(ChatFormatting.AQUA));
        devLastHint = click;
        AlpakaPrefix.send(line);
    }

    /** The click event of the last end-of-run line; for the screenshot tour, which clicks it. */
    public static ClickEvent devLastHint;

    /** Plays a finished run through the store and the chat line as if it had just ended; for the tour. */
    public static void devFinish(DungeonRun run) {
        finished(run);
    }
}
